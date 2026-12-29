using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
namespace UltraCine.Windows;
internal sealed record Resume(long TitleId,long SourceId,long Position,long Duration,long Updated);
internal sealed record Opening(int Start,int End,bool Auto);
internal sealed class UserState
{
    public HashSet<long> Favorites {get;set;}=new();
    public Dictionary<long,Resume> Recent {get;set;}=new();
    public Dictionary<long,Opening> Openings {get;set;}=new();
    public Dictionary<long,int> MetadataLinks {get;set;}=new();
    public int Volume {get;set;}=80;
    public static UserState Load(string path)
    {
        try {return JsonSerializer.Deserialize<UserState>(File.ReadAllText(path))??new();}catch{return new();}
    }
    public void Save(string path)
    {
        // Atomic replacement; no streaming URLs or token in preferences.
        Directory.CreateDirectory(Path.GetDirectoryName(path)!);
        string tmp=path+"."+Guid.NewGuid().ToString("N")+".tmp";
        try{File.WriteAllText(tmp,JsonSerializer.Serialize(this));File.Move(tmp,path,true);}finally{if(File.Exists(tmp))File.Delete(tmp);}
    }
    public void Record(long title,long source,long position,long duration)
    {
        if(title<=0||source<=0||duration<=0||position<0)return;
        if(position>=duration-15000){if(Recent.TryGetValue(title,out var old)&&old.SourceId==source)Recent.Remove(title);return;}
        if(position<5000)return;
        Recent[title]=new(title,source,position,duration,DateTimeOffset.UtcNow.ToUnixTimeSeconds());
        foreach(long k in Recent.Values.OrderByDescending(x=>x.Updated).Skip(500).Select(x=>x.TitleId).ToArray())Recent.Remove(k);
    }
}
internal sealed class TokenStore
{
    readonly string path;
    public TokenStore(string path){this.path=path;}
    public string? Read(){try{return Encoding.UTF8.GetString(ProtectedData.Unprotect(File.ReadAllBytes(path),null,DataProtectionScope.CurrentUser));}catch{return null;}}
    public void Clear(){if(File.Exists(path))File.Delete(path);}
    public void Save(string token)
    {
        if(!Metadata.ValidToken(token))throw new ArgumentException();
        Directory.CreateDirectory(Path.GetDirectoryName(path)!);
        string tmp=path+".tmp";
        try{File.WriteAllBytes(tmp,ProtectedData.Protect(Encoding.UTF8.GetBytes(token),null,DataProtectionScope.CurrentUser));File.Move(tmp,path,true);}finally{if(File.Exists(tmp))File.Delete(tmp);}
    }
}
