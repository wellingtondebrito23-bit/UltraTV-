using System.Net;
using System.Net.Http.Headers;
using System.Text.Json;
using System.Text.RegularExpressions;
namespace UltraCine.Windows;

internal sealed record MovieQuery(string Title,string Year,bool TV);
internal sealed record MetaInfo(int Id,string Name,string Description,string? PosterPath,long Timestamp,string Notice="",string Status="",string Facts="",bool HasSynopsis=false,bool HasPoster=false);
internal sealed record CoverageRow(string Category,int Total,int Eligible,int Matched,int Covers,int Synopses,int Partial,int Unresolved,int Pending,int DamagedCovers);
internal sealed class Metadata : IDisposable
{
    readonly HttpClient http;
    readonly SemaphoreSlim gate=new(1);
    readonly TokenStore tokens;
    readonly string cache;
    long blockedUntil,nextRequest;
    bool authRejected;
    int writes;
    const string Qualifier=@"(?:DUB(?:LADO)?|LEG(?:ENDADO)?|L|DUAL|4K|FHD|UHD|HD|HDR|1080P|720P|2160P|PT[- ]?BR|WEB[- ]?DL|BLURAY|HEVC|X26[45]|H26[45])";
    static readonly Regex Prefix=new(@"^\s*(?:\[(?:"+Qualifier+@")(?:[ /+,-]+"+Qualifier+@")*\]|\((?:"+Qualifier+@")(?:[ /+,-]+"+Qualifier+@")*\))\s*",RegexOptions.IgnoreCase);
    static readonly Regex Suffix=new(@"\s*(?:\[(?:"+Qualifier+@")(?:[ /+,-]+"+Qualifier+@")*\]|\((?:"+Qualifier+@")(?:[ /+,-]+"+Qualifier+@")*\))\s*$",RegexOptions.IgnoreCase);
    public Metadata(TokenStore tokens,string cache,HttpMessageHandler? fixture=null)
    {
        this.tokens=tokens;this.cache=cache;Directory.CreateDirectory(cache);
        http=new HttpClient(fixture??new HttpClientHandler{AllowAutoRedirect=false}){Timeout=TimeSpan.FromSeconds(15)};
    }
    public bool Enabled=>tokens.Read()!=null;
    public bool CanQuery=>!authRejected&&Environment.TickCount64>=blockedUntil;
    public string ConnectionNotice=>authRejected?"Credencial TMDB rejeitada; valide novamente nas configurações.":Environment.TickCount64<blockedUntil?"Pausa automática: limite temporário do TMDB.":"";
    public void ResetSession(){authRejected=false;}
    public static bool ValidToken(string? t)=>t!=null&&Regex.IsMatch(t,@"^[A-Za-z0-9._-]{30,600}$");
    public static MovieQuery Query(TitleRow row)
    {
        string title=row.Name.Trim(),year="";
        bool tv=row.Seasons>0||row.Category is "Séries" or "Doramas" or "Animes";
        for(int i=0;i<12;i++)
        {
            string before=title;
            title=Prefix.Replace(title,"").Trim();title=Suffix.Replace(title,"").Trim();
            // Only remove explicit bracketed years; preserve significant numbers in titles.
            if(year=="")
            {
                var y=Regex.Match(title,@"\s*(?:\((19\d{2}|20\d{2})\)|\[(19\d{2}|20\d{2})\])\s*$");
                if(y.Success){year=y.Groups[1].Success?y.Groups[1].Value:y.Groups[2].Value;title=title[..y.Index].Trim();}
            }
            if(tv)title=Regex.Replace(title,@"\s+(?:[-–—:]\s*)?(?:S\d{1,3}\s*E\d{1,4}|T\d{1,3}\s*E\d{1,4})\s*$","",RegexOptions.IgnoreCase).Trim();
            if(title==before)break;
        }
        if(title.Length>240||title.Contains("://")||title.Contains('@')||title.Contains('/')||title.Contains('\\')||title.Any(char.IsControl)||string.IsNullOrWhiteSpace(TextRules.Normalize(title)))title="";
        return new(title,year,tv);
    }
    public static bool Eligible(TitleRow row)=>(row.Category is "Filmes" or "Séries" or "Infantil" or "Animes" or "Doramas") && Query(row).Title!="";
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
    static int ReadInt(JsonElement x,string key)=>x.TryGetProperty(key,out var v)&&v.TryGetInt32(out var n)?n:0;
    static bool ValidPoster(string path)=>Regex.IsMatch(path,@"^/[A-Za-z0-9_-]{1,160}\.(jpg|png|webp)$");
    internal static string SelectPoster(JsonElement images)
    {
        if(!images.TryGetProperty("posters",out var array)||array.ValueKind!=JsonValueKind.Array)return "";
        // Locale-aware provider images only; never use an unrelated title's image.
        return array.EnumerateArray().Select(p=>new{Path=ReadString(p,"file_path"),Lang=ReadString(p,"iso_639_1"),Votes=ReadInt(p,"vote_count"),Width=ReadInt(p,"width")})
            .Where(p=>ValidPoster(p.Path)&&p.Width>0).OrderBy(p=>p.Lang=="pt"?0:p.Lang=="en"?1:p.Lang==""?2:3).ThenByDescending(p=>p.Votes).ThenByDescending(p=>p.Width).Select(p=>p.Path).FirstOrDefault()??"";
    }
    internal static string BuildFacts(JsonElement detail,bool tv)
    {
        var items=new List<string>();
        var date=ReadString(detail,tv?"first_air_date":"release_date");if(Regex.IsMatch(date,@"^\d{4}-\d{2}-\d{2}$"))items.Add(date[..4]);
        if(detail.TryGetProperty("genres",out var genres)&&genres.ValueKind==JsonValueKind.Array)
        {
            var names=genres.EnumerateArray().Select(g=>ReadString(g,"name")).Where(n=>n.Length>0&&n.Length<70).Take(4).ToArray();
            if(names.Length>0)items.Add(string.Join(" / ",names));
        }
        int runtime=ReadInt(detail,"runtime");if(runtime>0&&runtime<1440)items.Add(runtime+" min");
        if(tv){int seasons=ReadInt(detail,"number_of_seasons"),episodes=ReadInt(detail,"number_of_episodes");if(seasons>0)items.Add(seasons+" temporada(s) TMDB");if(episodes>0)items.Add(episodes+" episódio(s) TMDB");}
        if(detail.TryGetProperty("vote_average",out var rating)&&rating.TryGetDouble(out double score)&&score>0&&score<=10&&ReadInt(detail,"vote_count")>0)items.Add("TMDB "+score.ToString("0.0",System.Globalization.CultureInfo.GetCultureInfo("pt-BR"))+"/10");
        var original=ReadString(detail,tv?"original_name":"original_title");var name=ReadString(detail,tv?"name":"title");
        if(original.Length>0&&original.Length<=240&&!original.Any(char.IsControl)&&TextRules.Normalize(original)!=TextRules.Normalize(name))items.Add("Original: "+original);
        return string.Join(" • ",items);
    }
    async Task<byte[]> Get(string url,string? token,int limit,CancellationToken ct)
    {
        var uri=new Uri(url);
        if(uri.Scheme!="https"||uri.Host!=(token==null?"image.tmdb.org":"api.themoviedb.org")||!uri.IsDefaultPort)throw new InvalidOperationException();
        if(!CanQuery)throw new InvalidOperationException(ConnectionNotice);
        long now=Environment.TickCount64;int delay=(int)Math.Max(0,nextRequest-now);if(delay>0)await Task.Delay(delay,ct);
        nextRequest=Environment.TickCount64+350;
        using var req=new HttpRequestMessage(HttpMethod.Get,uri);if(token!=null)req.Headers.Authorization=new AuthenticationHeaderValue("Bearer",token);
        using var res=await http.SendAsync(req,HttpCompletionOption.ResponseHeadersRead,ct);
        if(res.StatusCode==(HttpStatusCode)429)
        {
            var wait=res.Headers.RetryAfter?.Delta?.TotalSeconds??(res.Headers.RetryAfter?.Date-DateTimeOffset.UtcNow)?.TotalSeconds??60;
            blockedUntil=Environment.TickCount64+(long)(Math.Clamp(wait,60,86400)*1000);throw new InvalidOperationException(ConnectionNotice);
        }
        if(token!=null&&(res.StatusCode is HttpStatusCode.Unauthorized or HttpStatusCode.Forbidden)){authRejected=true;throw new InvalidOperationException(ConnectionNotice);}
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
            // Allow credential re-validation after a previous authentication rejection; never dismiss rate limiting.
            authRejected=false;
            var data=await Json("configuration",candidate,ct);
            if(!data.TryGetProperty("images",out var images)||ReadString(images,"secure_base_url")!="https://image.tmdb.org/t/p/")return false;
            tokens.Save(candidate);return true;
        }
        finally{gate.Release();}
    }
    public async Task<bool> ValidateExisting(CancellationToken ct)
    {
        string? token=tokens.Read();if(token==null)return false;
        await gate.WaitAsync(ct);
        try {authRejected=false;var data=await Json("configuration",token,ct);return data.TryGetProperty("images",out var images)&&ReadString(images,"secure_base_url")=="https://image.tmdb.org/t/p/";}
        finally{gate.Release();}
    }
    public void Disable(){tokens.Clear();ResetSession();}
    string FileName(long title)=>Path.Combine(cache,title+".json");
    string ImageName(long title,int provider)=>Path.Combine(cache,title+"-"+provider+".jpg");
    MetaInfo? ReadCache(long title)
    {
        try
        {
            string file=FileName(title);if(!File.Exists(file))return null;
            var item=JsonSerializer.Deserialize<MetaInfo>(File.ReadAllText(file));
            if(item==null||item.Id<0||item.Timestamp<=0)return null;
            if(item.Id==0)return item with{PosterPath=null};
            string path=ImageName(title,item.Id);return item with{PosterPath=PosterUsable(path)?path:null};
        }
        catch{return null;}
    }
    internal static bool PosterUsable(string path)
    {
        try{if(!File.Exists(path))return false;using var stream=File.OpenRead(path);using var image=Image.FromStream(stream,true,true);return image.Width>0&&image.Height>0&&image.Width<=1000&&image.Height<=1500;}
        catch{return false;}
    }
    static bool Fresh(MetaInfo item)
    {
        long age=UnixNow()-item.Timestamp;
        if(age<0||string.IsNullOrEmpty(item.Status))return false;
        if(item.Id>0)
        {
            if(item.HasPoster&&item.PosterPath==null)return false;
            return age<(item.PosterPath!=null&&item.HasSynopsis?7*86400:2*86400);
        }
        return (item.Status is "ambiguous" or "unmatched")&&age<86400;
    }
    public bool NeedsRefresh(TitleRow title,int manualId=0)
    {
        var item=ReadCache(title.Id);return Eligible(title)&&(item==null||(manualId>0&&item.Id!=manualId)||!Fresh(item));
    }
    public MetaInfo? Cached(long title,int manualId=0)
    {
        var row=ReadCache(title);return row is {Id:>0}&&(manualId<=0||row.Id==manualId)?row:null;
    }
    void SaveCache(long title,MetaInfo result)
    {
        string file=FileName(title),temp=file+"."+Guid.NewGuid().ToString("N")+".tmp";
        try{File.WriteAllText(temp,JsonSerializer.Serialize(result with{PosterPath=null}));File.Move(temp,file,true);}
        finally{try{if(File.Exists(temp))File.Delete(temp);}catch{}}
    }
    void MaintainPosterCache()
    {
        // Keep the metadata of every visited title; only posters are evicted by disk budget.
        if(++writes%128!=1)return;
        try
        {
            var files=Directory.EnumerateFiles(cache,"*.jpg").Select(f=>new FileInfo(f)).Where(f=>Regex.IsMatch(f.Name,@"^\d+-\d+\.jpg$")).OrderBy(f=>f.LastWriteTimeUtc).ToArray();
            long bytes=files.Sum(f=>f.Length);if(bytes<=1024L*1024*1024)return;
            foreach(var f in files){if(bytes<=900L*1024*1024)break;long size=f.Length;try{f.Delete();bytes-=size;}catch{}}
        }catch{}
    }
    public void Invalidate(long title){try{File.Delete(FileName(title));}catch{}}
    public async Task<string?> Probe(TitleRow title,int provider,CancellationToken ct)
    {
        string? token=tokens.Read();if(provider<=0||token==null||!CanQuery||!Eligible(title))return null;
        var query=Query(title);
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
    async Task<(int Id,string Notice)> Search(MovieQuery query,string language,string token,CancellationToken ct)
    {
        string kind=query.TV?"tv":"movie";
        string url=$"search/{kind}?language={language}&include_adult=false&query={Uri.EscapeDataString(query.Title)}"+(query.Year!=""?"&"+(query.TV?"first_air_date_year":"year")+"="+query.Year:"");
        var first=await Json(url+"&page=1",token,ct);var pages=new List<JsonElement>{first};
        int count=first.TryGetProperty("total_pages",out var p)&&p.TryGetInt32(out var n)?n:-1;
        if(count>0&&count<=4)for(int i=2;i<=count;i++)pages.Add(await Json(url+"&page="+i,token,ct));
        return Match(query,pages);
    }
    internal static string NegativeStatus(string notice)=>notice.StartsWith("Há ")||notice.StartsWith("Busca muito ampla")?"ambiguous":notice.StartsWith("Nenhuma")?"unmatched":"";
    static long UnixNow()=>DateTimeOffset.UtcNow.ToUnixTimeSeconds();
    static MetaInfo Missing(TitleRow title,string notice,string status="unavailable")=>new(0,title.Name,notice,null,0,"",status);
    public async Task<MetaInfo> Lookup(TitleRow title,bool force,int manualId,CancellationToken ct)
    {
        var raw=ReadCache(title.Id);if(raw!=null&&manualId>0&&raw.Id!=manualId)raw=null;
        var old=raw is {Id:>0}?raw:null;
        if(!Eligible(title))return Missing(title,"Título não elegível à pesquisa automática no TMDB.","ineligible");
        // Positive entries survive indefinitely offline; refresh details/partial records with a sensible TTL.
        if(!force&&raw!=null&&Fresh(raw))return raw;
        string? token=tokens.Read();if(token==null)return old??Missing(title,"Ative o TMDB nas configurações para buscar capas e sinopses.","disabled");
        if(!CanQuery)return old is null?Missing(title,ConnectionNotice,"paused"):old with{Notice=ConnectionNotice};
        var query=Query(title);await gate.WaitAsync(ct);
        int selected=manualId;
        try
        {
            string kind=query.TV?"tv":"movie";
            if(selected<=0)
            {
                // Keep a previously confirmed identity during updates; no silent relinking.
                if(old?.Id>0&&!string.IsNullOrEmpty(old.Status))selected=old.Id;
                else
                {
                    var match=await Search(query,"pt-BR",token,ct);
                    if(match.Id<=0&&NegativeStatus(match.Notice)=="unmatched"&&CanQuery)match=await Search(query,"en-US",token,ct);
                    selected=match.Id;
                    if(selected<=0)
                    {
                        var status=NegativeStatus(match.Notice);
                        if(status=="")return old??Missing(title,match.Notice);
                        var negative=new MetaInfo(0,title.Name,match.Notice,null,UnixNow(),"",status);
                        SaveCache(title.Id,negative);return negative;
                    }
                }
            }
            if(old!=null&&old.Id!=selected)old=null;
            var detail=await Json($"{kind}/{selected}?language=pt-BR",token,ct);
            if(!detail.TryGetProperty("id",out var got)||got.GetInt32()!=selected||detail.TryGetProperty("adult",out var adult)&&adult.ValueKind==JsonValueKind.True)throw new InvalidOperationException("Identidade TMDB inválida.");
            string name=ReadString(detail,query.TV?"name":"title"),overview=ReadString(detail,"overview"),poster=ReadString(detail,"poster_path");
            if(string.IsNullOrWhiteSpace(name))throw new InvalidOperationException("Título não confirmado.");
            string notice="";bool partial=false;
            if(overview==""||!ValidPoster(poster))
            {
                try
                {
                    var en=await Json($"{kind}/{selected}?language=en-US",token,ct);
                    if(en.TryGetProperty("id",out var ei)&&ei.GetInt32()==selected)
                    {
                        if(overview==""){var value=ReadString(en,"overview");if(value!=""){overview=value;notice="Sinopse em inglês; não há versão em português cadastrada.";}}
                        if(!ValidPoster(poster))poster=ReadString(en,"poster_path");
                    }
                }
                catch(OperationCanceledException){throw;}catch{partial=true;}
            }
            if(!ValidPoster(poster)&&CanQuery)
            {
                try{var images=await Json($"{kind}/{selected}/images?include_image_language=pt,en,null",token,ct);poster=SelectPoster(images);}
                catch(OperationCanceledException){throw;}catch{partial=true;}
            }
            string? image=old?.PosterPath;
            if(ValidPoster(poster)&&CanQuery)
            {
                try
                {
                    byte[] rawImage=await Get("https://image.tmdb.org/t/p/w342"+poster,null,700000,ct);
                    using var ms=new MemoryStream(rawImage);using var source=Image.FromStream(ms,true,true);
                    if(source.Width<1||source.Height<1||source.Width>1000||source.Height>1500)throw new InvalidDataException();
                    string target=ImageName(title.Id,selected),temp=target+"."+Guid.NewGuid().ToString("N")+".tmp";
                    try{using(var bitmap=new Bitmap(source)){bitmap.Save(temp,System.Drawing.Imaging.ImageFormat.Jpeg);}File.Move(temp,target,true);image=target;MaintainPosterCache();}
                    finally{try{if(File.Exists(temp))File.Delete(temp);}catch{}}
                }
                catch(OperationCanceledException){throw;}catch{partial=true;}
            }
            if(overview==""&&old?.HasSynopsis==true){overview=old.Description;notice=old.Notice;partial=true;}
            if(image==null||overview=="")partial=true;
            if(!CanQuery)notice=(notice+" "+ConnectionNotice).Trim();
            if(partial&&notice=="")notice="Algumas informações ou a capa ainda não estão disponíveis.";
            var result=new MetaInfo(selected,name,overview==""?"Sinopse ainda indisponível.":overview,image,UnixNow(),notice,partial?"partial":"matched",BuildFacts(detail,query.TV),overview!="",image!=null);
            SaveCache(title.Id,result);return result;
        }
        catch(OperationCanceledException){throw;}
        catch{return old is null?Missing(title,ConnectionNotice!=""?ConnectionNotice:"Consulta indisponível. Confira a integração e a conexão."):old with{Notice=ConnectionNotice!=""?ConnectionNotice:"Dados em cache; atualização indisponível."};}
        finally{gate.Release();}
    }
    // Read-only audit: no tokens, source URLs or network requests. Legacy entries are counted conservatively.
    public List<CoverageRow> Coverage(IEnumerable<TitleRow> rows,IReadOnlyDictionary<long,int> manualLinks)
    {
        var counts=new Dictionary<string,int[]>();
        foreach(var title in rows)
        {
            if(!counts.TryGetValue(title.Category,out var a)){a=new int[9];counts[title.Category]=a;}
            a[0]++;
            if(!Eligible(title))continue;
            a[1]++;
            var item=ReadCache(title.Id);if(manualLinks.TryGetValue(title.Id,out var manual)&&item?.Id!=manual)item=null;
            if(item is {Id:>0})
            {
                a[2]++;if(item.PosterPath!=null)a[3]++;if(item.HasSynopsis)a[4]++;
                if(item.PosterPath==null&&File.Exists(ImageName(title.Id,item.Id)))a[8]++;
                if(item.PosterPath==null||!item.HasSynopsis||item.Status=="partial")a[5]++;
            }
            else if(item?.Status is "unmatched" or "ambiguous")a[6]++;else a[7]++;
        }
        return counts.OrderBy(x=>x.Key).Select(x=>new CoverageRow(x.Key,x.Value[0],x.Value[1],x.Value[2],x.Value[3],x.Value[4],x.Value[5],x.Value[6],x.Value[7],x.Value[8])).ToList();
    }
    public void Dispose(){http.Dispose();}
}
