using System.Text.Json;
using LibVLCSharp.Shared;
namespace UltraCine.Windows;

internal static class SelfTest
{
    public static int Run(string fixture,string video,string report)
    {
        var checks=new List<string>();string? failure=null;
        string dir=Path.Combine(Path.GetTempPath(),"ultracine-win-qa-"+Guid.NewGuid().ToString("N"));Directory.CreateDirectory(dir);
        void Check(bool value,string label){if(!value)throw new InvalidOperationException(label);checks.Add(label);}
        try
        {
            var cat=new Catalog(Path.Combine(dir,"catalog.sqlite"));cat.Import(fixture);
            Check(cat.Counts()==(3L,4L),"Importação e contagens SQLite");
            Check(cat.Categories().Contains("Filmes")&&cat.Categories().Contains("Séries"),"Categorias");
            Check(cat.List("Filmes","aurora",0).Count==1,"Busca indexada normalizada");
            Check(cat.List("Filmes","%_",0).Count==0,"Curingas tratados literalmente");
            Check(cat.Find(2)?.Seasons==1&&cat.Sources(2).Count==2,"Temporadas e episódios");
            Check(cat.List("Todos","",0,new long[]{2}).Single().Id==2,"Filtro de favoritos");
            bool blocked=false;try{cat.Import(video);}catch{blocked=true;}
            Check(blocked&&cat.Counts()==(3L,4L),"Importação inválida preserva catálogo");
            Check(Catalog.AllowedUrl("https://example.invalid/video.mp4")&&!Catalog.AllowedUrl("file:///c:/private.txt")&&!Catalog.AllowedUrl("http://a:b@example.invalid/video"),"Validação de fontes");
            string statePath=Path.Combine(dir,"state.json");var state=new UserState();state.Favorites.Add(1);state.Record(2,2,12000,120000);state.MetadataLinks[2]=42;state.Save(statePath);
            var restored=UserState.Load(statePath);Check(restored.Favorites.Contains(1)&&restored.Recent[2].Position==12000&&restored.MetadataLinks[2]==42,"Favoritos e progresso persistentes");
            var token=new TokenStore(Path.Combine(dir,"token.dpapi"));string fake="synthetic_qa_token_not_a_real_credential_123";
            token.Save(fake);Check(token.Read()==fake&&!System.Text.Encoding.UTF8.GetString(File.ReadAllBytes(Path.Combine(dir,"token.dpapi"))).Contains(fake),"DPAPI protege credencial");token.Clear();
            JsonElement Parse(string json){using var d=JsonDocument.Parse(json);return d.RootElement.Clone();}
            var q=new MovieQuery("Aurora QA","2021",false);
            var page=Parse("""{"page":1,"total_pages":1,"results":[{"id":11,"title":"Aurora QA","release_date":"2021-01-01"},{"id":12,"title":"Aurora QA","release_date":"2022-01-01"}]}""");
            Check(Metadata.Match(q,new[]{page}).Id==11,"Correspondência por título e ano");
            Check(Metadata.Match(q with{Year=""},new[]{page}).Id==0,"Homônimos rejeitados");
            Check(Metadata.Match(q,new[]{Parse("""{"page":1,"total_pages":2,"results":[]}""")}).Id==0,"Paginações incompletas rejeitadas");
            Check(!Metadata.ValidToken("bad")&&Metadata.ValidToken(fake),"Formato da credencial");
            Check(cat.AllTitles().Count==3,"Auditoria lê todos os títulos");
            Check(Metadata.Query(new(9,"Filmes","","[DUB] Aurora QA (L) (2021) (HDR)",1,0))==new MovieQuery("Aurora QA","2021",false),"Limpeza de qualificadores em múltiplas posições");
            Check(Metadata.Query(new(10,"Animes","","Aurora QA S01E03",1,0))==new MovieQuery("Aurora QA","",true),"Anime sem temporada e marcador episódico");
            Check(Metadata.Query(new(11,"Filmes","","Aurora 2049",1,0)).Title=="Aurora 2049","Números significativos preservados");
            Check(!Metadata.Eligible(new(12,"Filmes","","https://example.invalid/media",1,0))&&!Metadata.Eligible(new(13,"TV ao vivo","","Canal QA",1,0)),"Títulos impróprios e categorias não TMDB bloqueados");
            var fallbackImages=Parse("""{"posters":[{"file_path":"/en.jpg","iso_639_1":"en","width":300,"vote_count":99},{"file_path":"/pt.jpg","iso_639_1":"pt","width":300,"vote_count":1},{"file_path":"https://evil.invalid/a.jpg","iso_639_1":"pt","width":400,"vote_count":999}]}""");
            Check(Metadata.SelectPoster(fallbackImages)=="/pt.jpg","Capa da própria obra prioriza português e rejeita URL externa");
            var provider=new MetadataFixture();using(var meta=new Metadata(token,Path.Combine(dir,"metadata-qa"),provider))
            {
                token.Save(fake);
                Check(meta.ValidateExisting(CancellationToken.None).GetAwaiter().GetResult(),"Validação da credencial existente sem substituição");
                var title=new TitleRow(101,"Filmes","","Aurora QA (L) (2021)",1,0);
                var result=meta.Lookup(title,false,0,CancellationToken.None).GetAwaiter().GetResult();
                Check(result.Id==11&&result.HasSynopsis&&result.PosterPath!=null&&Metadata.PosterUsable(result.PosterPath)&&result.Description.Contains("Synthetic English")&&result.Notice.Contains("inglês")&&result.Facts.Contains("Drama")&&result.Facts.Contains("90 min"),"Busca EN, sinopse alternativa, imagens da obra e fatos");
                int previous=provider.Calls;var hit=meta.Lookup(title,false,0,CancellationToken.None).GetAwaiter().GetResult();
                Check(hit.Id==11&&provider.Calls==previous,"Cache positivo evita novas requisições");
                var missing=new TitleRow(102,"Filmes","","Ausente QA",1,0);
                Check(meta.Lookup(missing,false,0,CancellationToken.None).GetAwaiter().GetResult().Status=="unmatched","Ausente identificado sem associação falsa");
                previous=provider.Calls;meta.Lookup(missing,false,0,CancellationToken.None).GetAwaiter().GetResult();
                Check(provider.Calls==previous,"Cache negativo evita buscas repetidas");
                var ambiguous=new TitleRow(103,"Filmes","","Homônimo QA",1,0);
                Check(meta.Lookup(ambiguous,false,0,CancellationToken.None).GetAwaiter().GetResult().Status=="ambiguous","Homônimo mantém revisão manual");
                Check(meta.Cached(title.Id,999)==null,"Vínculo manual diferente não reutiliza capa errada");
                var pending=new TitleRow(104,"Filmes","","Pendente QA",1,0);
                var coverage=meta.Coverage(new[]{title,missing,ambiguous,pending},new Dictionary<long,int>()).Single();
                Check(coverage.Total==4&&coverage.Matched==1&&coverage.Covers==1&&coverage.Synopses==1&&coverage.Unresolved==2&&coverage.Pending==1,"Diagnóstico de todos os títulos separa coberturas, ausentes e pendentes");
                File.WriteAllBytes(result.PosterPath!,new byte[]{1,2,3,4});
                coverage=meta.Coverage(new[]{title},new Dictionary<long,int>()).Single();
                Check(coverage.Covers==0&&coverage.DamagedCovers==1&&meta.NeedsRefresh(title),"Diagnóstico detecta imagem corrompida");
                var repaired=meta.Lookup(title,false,0,CancellationToken.None).GetAwaiter().GetResult();
                Check(repaired.PosterPath!=null&&Metadata.PosterUsable(repaired.PosterPath),"Capa corrompida é reparada ao navegar");
                provider.Limit=true;previous=provider.Calls;meta.Lookup(pending,true,0,CancellationToken.None).GetAwaiter().GetResult();
                Check(!meta.CanQuery&&provider.Calls==previous+1,"HTTP 429 pausa as consultas");
                previous=provider.Calls;meta.Lookup(pending,true,0,CancellationToken.None).GetAwaiter().GetResult();
                Check(provider.Calls==previous,"Fila respeita a pausa do provedor");
                Check(token.Read()==fake,"Falhas de rede preservam credencial DPAPI");
            }
            var authFixture=new MetadataFixture{Reject=true};using(var auth=new Metadata(token,Path.Combine(dir,"auth-qa"),authFixture))
            {
                var candidate=new TitleRow(105,"Filmes","","Aurora QA",1,0);
                auth.Lookup(candidate,false,0,CancellationToken.None).GetAwaiter().GetResult();
                Check(!auth.CanQuery&&authFixture.Calls==1&&token.Read()==fake,"HTTP 401 interrompe a fila sem apagar a credencial");
                auth.Lookup(candidate,true,0,CancellationToken.None).GetAwaiter().GetResult();
                Check(authFixture.Calls==1,"Credencial rejeitada não gera novas consultas automáticas");
            }
            token.Clear();
            Core.Initialize();using var lib=new LibVLC("--quiet","--vout=dummy","--aout=dummy","--no-video-title-show");
            using var player=new MediaPlayer(lib);using var media=new Media(lib,video,FromType.FromPath);
            Check(player.Play(media),"LibVLC aceita mídia de teste");
            var deadline=DateTime.UtcNow.AddSeconds(18);bool advanced=false;
            while(DateTime.UtcNow<deadline){if(player.Time>=700&&player.Length>1000){advanced=true;break;}Thread.Sleep(100);}
            Check(advanced,"Decodificação local com avanço de posição");
            player.Stop();
            ApplicationConfiguration.Initialize();
            using(var form=new MainForm(dir))
            {
                form.Show();var uiDeadline=DateTime.UtcNow.AddSeconds(10);
                while(!form.CatalogUiReady&&DateTime.UtcNow<uiDeadline){Application.DoEvents();Thread.Sleep(30);}
                Check(form.Visible&&form.CatalogUiReady,"Janela nativa e catálogo carregados");
                form.Close();Application.DoEvents();
            }
        }
        catch(Exception e){failure=e.GetType().Name+": "+e.Message;}
        finally{try{Directory.Delete(dir,true);}catch{}}
        File.WriteAllText(report,JsonSerializer.Serialize(new{success=failure==null,passed=checks.Count,checks,failure},new JsonSerializerOptions{WriteIndented=true}));
        return failure==null?0:1;
    }
}
