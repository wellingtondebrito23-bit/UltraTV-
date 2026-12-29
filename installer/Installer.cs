using System;
using System.Diagnostics;
using System.Drawing;
using System.IO;
using System.IO.Compression;
using System.Linq;
using System.Reflection;
using System.Security.Cryptography;
using System.Text;
using System.Threading.Tasks;
using System.Windows.Forms;
using System.Collections.Generic;

internal static class Installer
{
    private static readonly byte[] Magic = Encoding.ASCII.GetBytes("UCWINSETUP001END");
    private const int FooterSize = 16 + 8 + 32;
    private static readonly string Self = Assembly.GetExecutingAssembly().Location;
    private static string Hex(byte[] bytes) { return BitConverter.ToString(bytes).Replace("-", "").ToLowerInvariant(); }
    private static byte[] Hash(Stream stream) { using (var sha=SHA256.Create()) { return sha.ComputeHash(stream); } }
    private static bool Equal(byte[] a, byte[] b) { return a.SequenceEqual(b); }
    private static byte[] ReadBytes(Stream s, int count)
    {
        var b=new byte[count]; int n=0;
        while(n<count) { int got=s.Read(b,n,count-n); if(got==0)throw new EndOfStreamException(); n+=got; }
        return b;
    }
    private static string EntryPath(string root, string name)
    {
        if(String.IsNullOrEmpty(name)||name.IndexOf('\\')>=0||name.IndexOf(':')>=0||name.StartsWith("/")||name.Split('/').Any(x=>x==".."||x=="."||x==""||x.EndsWith(".")||x.EndsWith(" ")))
            throw new InvalidDataException("Caminho inválido no pacote.");
        string prefix=Path.GetFullPath(root).TrimEnd(Path.DirectorySeparatorChar)+Path.DirectorySeparatorChar;
        string result=Path.GetFullPath(Path.Combine(root,name.Replace('/',Path.DirectorySeparatorChar)));
        if(!result.StartsWith(prefix,StringComparison.OrdinalIgnoreCase))throw new InvalidDataException("Caminho externo ao pacote.");
        return result;
    }
    private static void CheckReparse(string path)
    {
        if(Directory.Exists(path)||File.Exists(path))
            if((File.GetAttributes(path)&FileAttributes.ReparsePoint)!=0)throw new IOException("Pasta redirecionada não permitida na instalação.");
    }
    private static void CopyExactly(Stream input,Stream output,long count)
    {
        byte[] buffer=new byte[1024*1024];
        while(count>0){int n=input.Read(buffer,0,(int)Math.Min(buffer.Length,count));if(n<=0)throw new EndOfStreamException();output.Write(buffer,0,n);count-=n;}
    }
    private static void MakeShortcut(string folder,string exe)
    {
        if(String.IsNullOrWhiteSpace(folder))return;
        Directory.CreateDirectory(folder);
        string path=Path.Combine(folder,"UltraCine QA.lnk");
        Type shellType=Type.GetTypeFromProgID("WScript.Shell",true);
        object shell=Activator.CreateInstance(shellType);
        object shortcut=null;
        try{
            shortcut=shellType.InvokeMember("CreateShortcut",BindingFlags.InvokeMethod,null,shell,new object[]{path});
            Type t=shortcut.GetType();
            t.InvokeMember("TargetPath",BindingFlags.SetProperty,null,shortcut,new object[]{exe});
            t.InvokeMember("WorkingDirectory",BindingFlags.SetProperty,null,shortcut,new object[]{Path.GetDirectoryName(exe)});
            t.InvokeMember("Description",BindingFlags.SetProperty,null,shortcut,new object[]{"UltraCine para Windows (QA privado)"});
            t.InvokeMember("IconLocation",BindingFlags.SetProperty,null,shortcut,new object[]{exe+",0"});
            t.InvokeMember("Save",BindingFlags.InvokeMethod,null,shortcut,null);
        } finally {
            if(shortcut!=null && System.Runtime.InteropServices.Marshal.IsComObject(shortcut))System.Runtime.InteropServices.Marshal.FinalReleaseComObject(shortcut);
            if(System.Runtime.InteropServices.Marshal.IsComObject(shell))System.Runtime.InteropServices.Marshal.FinalReleaseComObject(shell);
        }
    }
    private static bool MatchInstallation(ZipArchive zip,string root)
    {
        try{
            CheckReparse(root);
            foreach(var e in zip.Entries)
            {
                if(e.FullName.EndsWith("/"))continue;
                string dest=EntryPath(root,e.FullName);
                string parent=Path.GetDirectoryName(dest);
                while(!String.Equals(parent,root,StringComparison.OrdinalIgnoreCase)){CheckReparse(parent);parent=Path.GetDirectoryName(parent);}
                CheckReparse(dest);
                if(!File.Exists(dest)||new FileInfo(dest).Length!=e.Length)return false;
                using(var a=e.Open())using(var b=File.OpenRead(dest))if(!Equal(Hash(a),Hash(b)))return false;
            }
            // Reject additional executable/DLL or other injected files, or unlisted directories.
            var names=new HashSet<string>(zip.Entries.Where(x=>!x.FullName.EndsWith("/")).Select(x=>EntryPath(root,x.FullName)),StringComparer.OrdinalIgnoreCase);
            var dirs=new Stack<string>(); dirs.Push(root);
            while(dirs.Count!=0){var dir=dirs.Pop();CheckReparse(dir);foreach(var f in Directory.GetFiles(dir)){CheckReparse(f);if(!names.Contains(f))return false;}foreach(var d in Directory.GetDirectories(dir)){CheckReparse(d);dirs.Push(d);}}
            return true;
        }catch{return false;}
    }
    private static string Install(Action<string> status)
    {
        if(!Environment.Is64BitOperatingSystem)throw new PlatformNotSupportedException("É necessário Windows de 64 bits.");
        string local=Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData);
        if(String.IsNullOrEmpty(local))throw new IOException("Não foi possível localizar os dados do usuário.");
        string programs=Path.Combine(local,"Programs");
        string baseDir=Path.Combine(programs,"UltraCine");
        CheckReparse(programs);CheckReparse(baseDir);Directory.CreateDirectory(baseDir);
        string stage=Path.Combine(baseDir,".install-"+Guid.NewGuid().ToString("N"));
        string tempZip=Path.Combine(baseDir,".payload-"+Guid.NewGuid().ToString("N")+".zip");
        try {
            status("Verificando o pacote privado...");
            byte[] expected;long length;
            using(var src=new FileStream(Self,FileMode.Open,FileAccess.Read,FileShare.Read)){
                if(src.Length<FooterSize)throw new InvalidDataException("Pacote incompleto.");
                src.Seek(-FooterSize,SeekOrigin.End);
                if(!Equal(ReadBytes(src,16),Magic))throw new InvalidDataException("Instalador sem catálogo e dependências.");
                length=BitConverter.ToInt64(ReadBytes(src,8),0);
                expected=ReadBytes(src,32);
                if(length<=0||length>2L*1024*1024*1024||length>src.Length-FooterSize)throw new InvalidDataException("Tamanho inválido.");
                src.Position=src.Length-FooterSize-length;
                using(var output=new FileStream(tempZip,FileMode.CreateNew,FileAccess.Write,FileShare.None))CopyExactly(src,output,length);
            }
            string id=Hex(expected).Substring(0,16);
            using(var payload=File.OpenRead(tempZip))
            {
                if(!Equal(Hash(payload),expected))throw new InvalidDataException("O arquivo está danificado. Baixe novamente.");
                payload.Position=0;
                using(var zip=new ZipArchive(payload,ZipArchiveMode.Read,false)){
                    var files=zip.Entries.Where(e=>!e.FullName.EndsWith("/")).ToList();
                    if(files.Count==0||files.Count>10000||files.Sum(e=>e.Length)>2L*1024*1024*1024)throw new InvalidDataException("Pacote inválido.");
                    if(zip.GetEntry("UltraCine.exe")==null||zip.GetEntry("catalog.ucatalog")==null) throw new InvalidDataException("Aplicativo ou catálogo ausente.");
                    var dest=Path.Combine(baseDir,"1.0-QA-"+id);
                    var paths=new HashSet<string>(StringComparer.OrdinalIgnoreCase);
                    foreach(var entry in files){
                        string p=EntryPath(stage,entry.FullName);
                        if(!paths.Add(p))throw new InvalidDataException("Arquivo duplicado.");
                        var parts=entry.FullName.Split('/');
                        foreach(var part in parts){
                            var stem=part.Split('.')[0].ToUpperInvariant();
                            if(stem=="CON"||stem=="PRN"||stem=="AUX"||stem=="NUL"||System.Text.RegularExpressions.Regex.IsMatch(stem,@"^(COM|LPT)[1-9]$"))throw new InvalidDataException("Nome de dispositivo não permitido.");
                        }
                    }
                    if(Directory.Exists(dest)&&MatchInstallation(zip,dest)){
                        status("Instalação existente verificada.");
                        return Path.Combine(dest,"UltraCine.exe");
                    }
                    if(Directory.Exists(dest)||File.Exists(dest))dest += "-repair-"+Guid.NewGuid().ToString("N").Substring(0,8);
                    status("Instalando o UltraCine e as dependências...");
                    Directory.CreateDirectory(stage);int done=0;
                    foreach(var entry in files){
                        string target=EntryPath(stage,entry.FullName);
                        Directory.CreateDirectory(Path.GetDirectoryName(target));
                        using(var from=entry.Open())using(var to=new FileStream(target,FileMode.CreateNew,FileAccess.Write,FileShare.None))from.CopyTo(to);
                        if(new FileInfo(target).Length!=entry.Length)throw new InvalidDataException("Arquivo extraído incompleto.");
                        if(++done%100==0)status("Instalando: "+done+" de "+files.Count+" arquivos");
                    }
                    status("Conferindo os arquivos instalados...");
                    if(!MatchInstallation(zip,stage))throw new InvalidDataException("A verificação de instalação falhou.");
                    Directory.Move(stage,dest);
                    return Path.Combine(dest,"UltraCine.exe");
                }
            }
        } finally {
            try{if(File.Exists(tempZip))File.Delete(tempZip);}catch{}
            try{if(Directory.Exists(stage))Directory.Delete(stage,true);}catch{}
        }
    }
    private static void Finish(string exe,Action<string> status)
    {
        status("Criando atalhos...");
        MakeShortcut(Environment.GetFolderPath(Environment.SpecialFolder.DesktopDirectory),exe);
        MakeShortcut(Environment.GetFolderPath(Environment.SpecialFolder.Programs),exe);
        status("Abrindo o UltraCine...");
        Process.Start(new ProcessStartInfo(exe){WorkingDirectory=Path.GetDirectoryName(exe),UseShellExecute=true});
    }
    [STAThread]
    private static int Main(string[] args)
    {
        // Optional unattended switch for testing and deployment. No elevation, firewall or policy changes.
        bool quiet=args.Length==1&&args[0]=="--quiet";
        if(quiet){try{string exe=Install(delegate{});Finish(exe,delegate{});return 0;}catch{return 1;}}
        Application.EnableVisualStyles();
        Application.SetCompatibleTextRenderingDefault(false);
        int exit=0;
        using(var form=new Form{Text="UltraCine • Instalação",Width=520,Height=218,StartPosition=FormStartPosition.CenterScreen,FormBorderStyle=FormBorderStyle.FixedDialog,MaximizeBox=false,MinimizeBox=false,ControlBox=false,BackColor=Color.FromArgb(15,26,40),ForeColor=Color.White})
        using(var title=new Label{Text="Instalando UltraCine",Font=new Font("Segoe UI",22,FontStyle.Bold),Left=24,Top=22,Width=452,Height=48})
        using(var label=new Label{Text="Preparando...",Font=new Font("Segoe UI",11),Left=27,Top=79,Width=445,Height=35})
        using(var bar=new ProgressBar{Left=28,Top=125,Width=445,Height=12,Style=ProgressBarStyle.Marquee,MarqueeAnimationSpeed=25})
        {
            form.Controls.AddRange(new Control[]{title,label,bar});
            form.Shown+=async delegate{
                Action<string> update=message=>{if(!form.IsDisposed)form.BeginInvoke((Action)(()=>{label.Text=message;}));};
                try{
                    string exe=await Task.Run(()=>Install(update));
                    // Shortcut COM creation on the original STA thread.
                    Finish(exe,message=>{label.Text=message;});
                }catch(Exception ex){
                    exit=1;
                    MessageBox.Show(form,"Não foi possível concluir a instalação.\n\n"+ex.Message+"\n\nNão desative as proteções do Windows. Seus dados de perfil não foram alterados.","UltraCine",MessageBoxButtons.OK,MessageBoxIcon.Error);
                }finally{form.Close();}
            };
            Application.Run(form);
        }
        return exit;
    }
}
