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
