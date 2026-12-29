$ErrorActionPreference = 'Stop'
$root = (Resolve-Path build/installer).Path
$csc = "$env:WINDIR\Microsoft.NET\Framework64\v4.0.30319\csc.exe"
$stub = Join-Path $root 'UltraCine-Setup-Stub.exe'
$fixture = Join-Path $root 'fixture'
New-Item -ItemType Directory -Path $fixture -Force | Out-Null
@'
using System;
using System.IO;
class Fixture { static void Main() { File.WriteAllText(Path.Combine(Path.GetTempPath(),"UltraCineInstallerQA-Launched.txt"), Environment.CurrentDirectory); } }
'@ | Set-Content -Encoding UTF8 "$root/Fixture.cs"
$fixtureExe = Join-Path $fixture "UltraCine.exe"
$fixtureSource = Join-Path $root "Fixture.cs"
& $csc /nologo /target:winexe /platform:x64 "/out:$fixtureExe" $fixtureSource
if($LASTEXITCODE -ne 0){throw "Compile fixture"}
Set-Content -Encoding UTF8 "$fixture/catalog.ucatalog" 'synthetic'
Set-Content -Encoding UTF8 "$fixture/qa-readme.txt" 'test only'
Compress-Archive -Path "$fixture/*" -DestinationPath "$root/fixture.zip"
python installer/pack.py "$stub" "$root/fixture.zip" "$root/fixture-setup.exe"
if($LASTEXITCODE -ne 0){throw "Pack fixture"}
$source=(Join-Path $root 'fixture-setup.exe')
$marker=Join-Path ([IO.Path]::GetTempPath()) 'UltraCineInstallerQA-Launched.txt'
Remove-Item $marker -ErrorAction SilentlyContinue
$profile = Join-Path ([Environment]::GetFolderPath('LocalApplicationData')) 'UltraCine\Windows'
New-Item -ItemType Directory -Path $profile -Force | Out-Null
$sentinel = Join-Path $profile 'setup-test-preserved.txt'
Set-Content $sentinel 'preserve'
function Run-Setup($exe, $expected){
  $p=Start-Process -FilePath $exe -ArgumentList '--quiet' -Wait -PassThru
  if($p.ExitCode -ne $expected){throw "Unexpected installer exit code: $($p.ExitCode), expected $expected"}
}
Run-Setup $source 0
for($i=0;$i -lt 30 -and !(Test-Path $marker);$i++){Start-Sleep -Milliseconds 250}
if(!(Test-Path $marker)){throw 'Application not launched'}
$dest=(Get-Content $marker -Raw).Trim()
if(!(Test-Path "$dest/catalog.ucatalog")){throw 'Catalog not installed'}
if((Get-FileHash "$dest/UltraCine.exe").Hash -ne (Get-FileHash "$fixture/UltraCine.exe").Hash){throw 'Application hash mismatch'}
if((Get-Content "$dest/catalog.ucatalog" -Raw).Trim() -ne 'synthetic'){throw 'Catalog mismatch'}
foreach($folder in @([Environment]::GetFolderPath('DesktopDirectory'),[Environment]::GetFolderPath('Programs'))){
  if([string]::IsNullOrWhiteSpace($folder)){throw 'Shortcut folder not found'}
  $link=Join-Path $folder 'UltraCine QA.lnk'
  if(!(Test-Path $link)){throw 'Shortcut not found'}
  $ws=New-Object -ComObject WScript.Shell
  $sc=$ws.CreateShortcut($link)
  if($sc.TargetPath -ne (Join-Path $dest 'UltraCine.exe')){throw 'Shortcut target mismatch'}
}
Remove-Item $marker
Run-Setup $source 0
for($i=0;$i -lt 30 -and !(Test-Path $marker);$i++){Start-Sleep -Milliseconds 250}
if((Get-Content $marker -Raw).Trim() -ne $dest){throw 'Reinstall did not reuse verified install'}
if((Get-Content $sentinel -Raw).Trim() -ne 'preserve'){throw 'Profile altered'}
# Tampered app should be repaired without overwriting previous installation or profile.
Set-Content "$dest/qa-readme.txt" 'changed'
Remove-Item $marker
Run-Setup $source 0
for($i=0;$i -lt 30 -and !(Test-Path $marker);$i++){Start-Sleep -Milliseconds 250}
$newDest=(Get-Content $marker -Raw).Trim()
if($newDest -eq $dest){throw 'Installer reused changed files'}
if((Get-Content "$dest/qa-readme.txt" -Raw).Trim() -ne 'changed'){throw 'Previous install overwritten'}
if((Get-Content "$newDest/qa-readme.txt" -Raw).Trim() -ne 'test only'){throw 'Repair incomplete'}
if((Get-Content $sentinel -Raw).Trim() -ne 'preserve'){throw 'Profile altered during repair'}
# Corrupt appended archive and test that it fails prior to launch.
Copy-Item $source "$root/corrupt.exe"
$f=[IO.File]::Open("$root/corrupt.exe",[IO.FileMode]::Open,[IO.FileAccess]::ReadWrite)
try{$f.Position=$f.Length-57;$x=$f.ReadByte();$f.Position=$f.Length-57;$f.WriteByte([byte]($x -bxor 1))}finally{$f.Dispose()}
Remove-Item $marker
Run-Setup "$root/corrupt.exe" 1
if(Test-Path $marker){throw 'Corrupted package launched'}
# Archive traversal is rejected even when trailer hash is correct.
@'
import zipfile,sys
with zipfile.ZipFile(sys.argv[1], 'w') as z:
    z.writestr("UltraCine.exe",b"fake")
    z.writestr("catalog.ucatalog", b"fake")
    z.writestr("../traversal.txt", b"not allowed")
'@ | Set-Content -Encoding UTF8 "$root/traversal.py"
python "$root/traversal.py" "$root/traversal.zip"
python installer/pack.py "$stub" "$root/traversal.zip" "$root/traversal.exe"
if($LASTEXITCODE -ne 0){throw 'Traversal fixture failed'}
Run-Setup "$root/traversal.exe" 1
if(Test-Path $marker){throw 'Traversal launched'}
$results=[ordered]@{success=$true;checks=@(
  'installer compilation','verified installation','catalog copied','application launch',
  'desktop and start menu shortcuts','reinstallation reuse','profile preservation','repair without overwrite',
  'corruption refusal','path traversal refusal')}
$results | ConvertTo-Json | Set-Content -Encoding utf8 "$root/installer-tests.json"
Get-Content "$root/installer-tests.json"
