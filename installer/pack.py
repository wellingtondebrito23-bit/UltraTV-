"""Append ZIP bytes, size and SHA-256 trailer to the compiled GUI launcher."""
import hashlib, pathlib, shutil, struct, sys, zipfile
if len(sys.argv) != 4:
    raise SystemExit("pack.py launcher.exe package.zip installer.exe")
launcher, payload, output = map(pathlib.Path, sys.argv[1:])
assert launcher.resolve() != output.resolve() and payload.resolve() != output.resolve()
with launcher.open('rb') as f:
    assert f.read(2) == b'MZ'
with zipfile.ZipFile(payload) as z:
    assert z.testzip() is None
    assert "UltraCine.exe" in z.namelist() and "catalog.ucatalog" in z.namelist()
with output.open('xb') as dst:
    with launcher.open('rb') as src:
        shutil.copyfileobj(src,dst)
    check=hashlib.sha256()
    size=0
    with payload.open('rb') as src:
        for block in iter(lambda: src.read(1024*1024), b''):
            dst.write(block); check.update(block); size+=len(block)
    dst.write(b'UCWINSETUP001END'+struct.pack('<Q',size)+check.digest())
print("payload_sha256="+check.hexdigest())
