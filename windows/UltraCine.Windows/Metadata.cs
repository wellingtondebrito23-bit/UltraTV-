using System.Diagnostics;
using System.Net;
using System.Net.Http.Headers;
using System.Text.Json;
using System.Text.RegularExpressions;
namespace UltraCine.Windows;

internal sealed record MovieQuery(string Title,string Year,bool TV);
internal sealed record MetaInfo(int Id,string Name,string Description,string? PosterPath,long Timestamp,string Notice="");
internal sealed class Metadata : IDisposable
{
    readonly HttpClient http=new(new HttpClientHandler{AllowAutoRedirect=false}){Timeout=TimeSpan.FromSeconds(12)};
    readonly SemaphoreSlim gate=new(1);
    readonly TokenStore tokens;
    readonly string cache;
    long blockedUntil,nextRequest;
    public Metadata(TokenStore tokens,string cache){this.tokens=tokens;this.cache=cache;Directory.CreateDirectory(cache);}
    public bool Enabled=>tokens.Read()!=null;
    public static bool ValidToken(string? t)=>t!=null&&Regex.IsMatch(t,@"^[A-Za-z0-9._-]{30,600}$");
    public static MovieQuery Query(TitleRow row)
    {
        string title=Regex.Replace(row.Name.Trim(),@"(?:\s*(?:\[(?:DUB|DUBLADO|LEG|LEGENDADO|L|DUAL|4K|FHD|HD|HDR|1080P|720P)\]|\((?:DUB|DUBLADO|LEG|LEGENDADO|DUAL|4K|FHD|HD|HDR)\)))+$","",RegexOptions.IgnoreCase).Trim();
        var year=Regex.Match(title,@"\s*\((19\d{2}|20\d{2})\)\s*$");if(year.Success)title=title[..year.Index].Trim();
        if(title.Length>240||title.Contains("://")||title.Contains('@')||title.Contains('/')||title.Contains('\\')||title.Any(char.IsControl))title="";
        return new(title,year.Success?year.Groups[1].Value:"",row.Seasons>0||row.Category is "Séries" or "Doramas");
    }
    internal static (int Id,string Notice) Match(MovieQuery query,IReadOnlyList<JsonElement> pages)
    {
        if(string.IsNullOrWhiteSpace(query.Title)||pages.Count==0)return(0,"Consulta incompleta.");
        if(!pages[0].TryGetProperty("total_pages",out var n)||!n.TryGetInt32(out int total))return(0,"Resposta incompleta.");
        if(total>4)return(0,"Busca muito ampla; vincule o ID correto.");
        if(total==0&&pages[0].TryGetProperty("total_results",out var zero)&&zero.TryGetInt32(out var count)&&count==0)return(0,"Nenhuma correspondência.");
        if(total<1||total!=pages.Count)return(0,"Resposta incompleta.");
        var wanted=TextRules.Normalize(query.Title);var matches=new HashSet<int>();
        for(int index=0;index<total;index++)
        {
            var page=pages[index];if(!page.TryGetProperty("page",out var num)||num.GetInt32()!=index+1||!page.TryGetProperty("total_pages",out var all)||all.GetInt32()!=total||!page.TryGetProperty("results",out var rows)||rows.ValueKind!=JsonValueKind.Array)return(0,"Resposta incompleta.");
            foreach(var item in rows.EnumerateArray())
            {
                if(!item.TryGetProperty("id",out var idValue)||!idValue.TryGetInt32(out int id)||id<=0)return(0,"Resposta incompleta.");
                if(item.TryGetProperty("adult",out var adult)&&adult.ValueKind==JsonValueKind.True)continue;
                string name=ReadString(item,query.TV?"name":"title"),original=ReadString(item,query.TV?"original_name":"original_title"),date=ReadString(item,query.TV?"first_air_date":"release_date");
                if(wanted!=TextRules.Normalize(name)&&wanted!=TextRules.Normalize(original))continue;
                if(query.Year!=""&&!date.StartsWith(query.Year+"-",StringComparison.Ordinal))continue;
                matches.Add(id);
            }
        }
        return matches.Count==1?(matches.Single(),""):matches.Count>1?(0,"Há obras homônimas; vincule o ID correto."):(0,"Nenhuma correspondência exata.");
    }
    static string ReadString(JsonElement x,string key)=>x.TryGetProperty(key,out var v)&&v.ValueKind==JsonValueKind.String?v.GetString()?.Trim()??"":"";
    async Task<byte[]> Get(string url,string? token,int limit,CancellationToken ct)
    {
        var uri=new Uri(url);
        if(uri.Scheme!="https"||uri.Host!=(token==null?"image.tmdb.org":"api.themoviedb.org")||!uri.IsDefaultPort)throw new InvalidOperationException();
        long now=Environment.TickCount64;if(now<blockedUntil)throw new InvalidOperationException("Aguarde o limite temporário do TMDB.");
        int delay=(int)Math.Max(0,nextRequest-now);if(delay>0)await Task.Delay(delay,ct);
        nextRequest=Environment.TickCount64+350;
        using var req=new HttpRequestMessage(HttpMethod.Get,uri);if(token!=null)req.Headers.Authorization=new AuthenticationHeaderValue("Bearer",token);
        using var res=await http.SendAsync(req,HttpCompletionOption.ResponseHeadersRead,ct);
        if(res.StatusCode==(HttpStatusCode)429){var wait=res.Headers.RetryAfter?.Delta?.TotalSeconds??60;blockedUntil=Environment.TickCount64+(long)(Math.Clamp(wait,60,86400)*1000);throw new InvalidOperationException("Limite temporário do TMDB.");}
        if(res.StatusCode is HttpStatusCode.Unauthorized or HttpStatusCode.Forbidden)throw new InvalidOperationException("Credencial TMDB não autorizada.");
        if(res.StatusCode!=HttpStatusCode.OK)throw new InvalidOperationException("TMDB indisponível.");
        if(res.Content.Headers.ContentLength>limit)throw new InvalidOperationException("Resposta grande.");
        using var stream=await res.Content.ReadAsStreamAsync(ct);using var output=new MemoryStream();byte[] b=new byte[8192];int n;
        while((n=await stream.ReadAsync(b,ct))>0){if(output.Length+n>limit)throw new InvalidOperationException("Resposta grande.");output.Write(b,0,n);}
        return output.ToArray();
    }
    async Task<JsonElement> Json(string path,string token,CancellationToken ct)
    { using var doc=JsonDocument.Parse(await Get("https://api.themoviedb.org/3/"+path,token,1024*1024,ct));return doc.RootElement.Clone(); }
    public async Task<bool> Activate(string candidate,CancellationToken ct)
    {
        candidate=Regex.Replace(candidate.Trim(),@"^Bearer\s+","",RegexOptions.IgnoreCase);
        if(!ValidToken(candidate))return false;
        await gate.WaitAsync(ct);
        try
        {
            var data=await Json("configuration",candidate,ct);
            if(!data.TryGetProperty("images",out var images)||ReadString(images,"secure_base_url")!="https://image.tmdb.org/t/p/")return false;
            tokens.Save(candidate);return true;
        }
        finally{gate.Release();}
    }
    public void Disable(){tokens.Clear();}
    string FileName(long title)=>Path.Combine(cache,title+".json");
    string ImageName(long title,int provider)=>Path.Combine(cache,title+"-"+provider+".jpg");
    public MetaInfo? Cached(long title)
    {
        try
        {
            var item=JsonSerializer.Deserialize<MetaInfo>(File.ReadAllText(FileName(title)));
            if(item==null||item.Id<=0)return null;
            return item with{PosterPath=File.Exists(ImageName(title,item.Id))?ImageName(title,item.Id):null};
        }
        catch{return null;}
    }
    public async Task<string?> Probe(TitleRow title,int provider,CancellationToken ct)
    {
        string? token=tokens.Read();if(provider<=0||token==null)return null;
        var query=Query(title);if(query.Title=="")return null;
        await gate.WaitAsync(ct);
        try
        {
            string type=query.TV?"tv":"movie";
            var detail=await Json($"{type}/{provider}?language=pt-BR",token,ct);
            if(!detail.TryGetProperty("id",out var id)||id.GetInt32()!=provider||detail.TryGetProperty("adult",out var adult)&&adult.ValueKind==JsonValueKind.True)return null;
            var name=ReadString(detail,query.TV?"name":"title");var date=ReadString(detail,query.TV?"first_air_date":"release_date");
            return name.Length>0&&name.Length<=240&&!name.Any(char.IsControl)?name+(date.Length>=4?" ("+date[..4]+")":""):null;
        }
        catch(OperationCanceledException){throw;}catch{return null;}finally{gate.Release();}
    }
    public void Invalidate(long title){try{File.Delete(FileName(title));}catch{}}
    public async Task<MetaInfo> Lookup(TitleRow title,bool force,int manualId,CancellationToken ct)
    {
        var old=Cached(title.Id);if(old!=null&&manualId>0&&old.Id!=manualId)old=null;
        if(old!=null&&!force&&DateTimeOffset.UtcNow.ToUnixTimeSeconds()-old.Timestamp<86400*3)return old;
        string? token=tokens.Read();if(token==null)return old??new(0,title.Name,"Ative o TMDB nas configurações para buscar capas e sinopses.",null,0);
        var query=Query(title);if(query.Title=="")return new(0,title.Name,"Título não elegível à consulta automática.",null,0);
        await gate.WaitAsync(ct);
        int selected=manualId;
        try
        {
            string kind=query.TV?"tv":"movie";
            if(selected<=0)
            {
                string url=$"search/{kind}?language=pt-BR&include_adult=false&query={Uri.EscapeDataString(query.Title)}"+(query.Year!=""?"&"+(query.TV?"first_air_date_year":"year")+"="+query.Year:"");
                var first=await Json(url+"&page=1",token,ct);var pages=new List<JsonElement>{first};
                int count=first.TryGetProperty("total_pages",out var p)&&p.TryGetInt32(out var n)?n:-1;
                if(count>0&&count<=4)for(int i=2;i<=count;i++)pages.Add(await Json(url+"&page="+i,token,ct));
                var match=Match(query,pages);selected=match.Id;
                if(selected<=0)return new(0,title.Name,match.Notice,null,0);
            }
            if(old!=null&&old.Id!=selected){Invalidate(title.Id);old=null;}
            var detail=await Json($"{kind}/{selected}?language=pt-BR",token,ct);
            if(!detail.TryGetProperty("id",out var got)||got.GetInt32()!=selected||detail.TryGetProperty("adult",out var adult)&&adult.ValueKind==JsonValueKind.True)throw new InvalidOperationException("Identidade TMDB inválida.");
            string name=ReadString(detail,query.TV?"name":"title"),overview=ReadString(detail,"overview"),poster=ReadString(detail,"poster_path"),date=ReadString(detail,query.TV?"first_air_date":"release_date");
            if(string.IsNullOrWhiteSpace(name))throw new InvalidOperationException("Título não confirmado.");
            if(overview==""||poster=="")
            {
                try{var en=await Json($"{kind}/{selected}?language=en-US",token,ct);if(en.TryGetProperty("id",out var ei)&&ei.GetInt32()==selected){if(overview==""){var text=ReadString(en,"overview");if(text!="")overview="Sinopse em inglês: "+text;}if(poster=="")poster=ReadString(en,"poster_path");}}
                catch(OperationCanceledException){throw;}catch{if(old!=null)return old with{Notice="Dados em cache; atualização parcial."};}
            }
            string? image=null;
            if(Regex.IsMatch(poster,@"^/[A-Za-z0-9_-]{1,160}\.(jpg|png|webp)$"))
            {
                try
                {
                    byte[] raw=await Get("https://image.tmdb.org/t/p/w342"+poster,null,700000,ct);
                    using var ms=new MemoryStream(raw);using var source=Image.FromStream(ms,true,true);
                    if(source.Width<1||source.Height<1||source.Width>1000||source.Height>1500)throw new InvalidDataException();
                    image=ImageName(title.Id,selected);string tmp=image+".tmp";
                    using(var bitmap=new Bitmap(source)){bitmap.Save(tmp,System.Drawing.Imaging.ImageFormat.Jpeg);}File.Move(tmp,image,true);
                }
                catch(OperationCanceledException){throw;}catch{if(old!=null)return old with{Notice="Capa em cache; atualização parcial."};}
            }
            string description=(date.Length>=4?date[..4]+" • ":"")+(overview==""?"Sinopse ainda indisponível.":overview);
            var result=new MetaInfo(selected,name,description,image,DateTimeOffset.UtcNow.ToUnixTimeSeconds());
            string file=FileName(title.Id),temp=file+".tmp";File.WriteAllText(temp,JsonSerializer.Serialize(result with{PosterPath=null}));File.Move(temp,file,true);
            // Bounded cache (old poster variants and unused details are deleted).
            foreach(var stale in Directory.EnumerateFiles(cache).Select(f=>new FileInfo(f)).OrderByDescending(x=>x.LastWriteTimeUtc).Skip(3200)){try{stale.Delete();}catch{}}
            return result;
        }
        catch(OperationCanceledException){throw;}
        catch{return old??new(0,title.Name,"Consulta indisponível. Confira a integração e a conexão.",null,0);}
        finally{gate.Release();}
    }
    public void Dispose(){http.Dispose();}
}
