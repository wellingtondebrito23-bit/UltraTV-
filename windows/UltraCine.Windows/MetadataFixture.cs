using System.Net;
using System.Text;
using System.Drawing.Imaging;
using System.Net.Http.Headers;
namespace UltraCine.Windows;

internal sealed class MetadataFixture : HttpMessageHandler
{
    public int Calls,ImageCalls;
    public bool Limit,Reject,InvalidImage;
    readonly byte[] poster;
    public MetadataFixture()
    {
        using var bmp=new Bitmap(48,72);using(var g=Graphics.FromImage(bmp)){g.Clear(Color.DarkSlateBlue);g.FillRectangle(Brushes.White,8,10,32,8);}
        using var output=new MemoryStream();bmp.Save(output,ImageFormat.Jpeg);poster=output.ToArray();
    }
    static HttpResponseMessage Json(string text)=>new(HttpStatusCode.OK){Content=new StringContent(text,Encoding.UTF8,"application/json")};
    protected override Task<HttpResponseMessage> SendAsync(HttpRequestMessage req,CancellationToken ct)
    {
        Calls++;var u=req.RequestUri!;
        if(u.Host=="image.tmdb.org")
        {
            if(req.Headers.Authorization!=null)throw new InvalidOperationException("Token enviado a imagens");
            ImageCalls++;
            return Task.FromResult(new HttpResponseMessage(HttpStatusCode.OK){Content=new ByteArrayContent(InvalidImage?new byte[]{1,2,3}:poster)});
        }
        if(u.Host!="api.themoviedb.org"||req.Headers.Authorization?.Scheme!="Bearer")throw new InvalidOperationException("Destino ou autenticação incorreta");
        if(Limit){var r=new HttpResponseMessage((HttpStatusCode)429);r.Headers.RetryAfter=new RetryConditionHeaderValue(TimeSpan.FromSeconds(70));return Task.FromResult(r);}
        if(Reject)return Task.FromResult(new HttpResponseMessage(HttpStatusCode.Unauthorized));
        string path=u.AbsolutePath,q=Uri.UnescapeDataString(u.Query);
        if(path.EndsWith("/configuration"))return Task.FromResult(Json("""{"images":{"secure_base_url":"https://image.tmdb.org/t/p/"}}"""));
        if(path.Contains("/search/"))
        {
            if(q.Contains("Ausente")||(q.Contains("Aurora")&&q.Contains("language=pt-BR")))return Task.FromResult(Json("""{"page":1,"total_pages":0,"total_results":0,"results":[]}"""));
            if(q.Contains("Homônimo"))return Task.FromResult(Json("""{"page":1,"total_pages":1,"results":[{"id":21,"title":"Homônimo QA"},{"id":22,"title":"Homônimo QA"}]}"""));
            return Task.FromResult(Json("""{"page":1,"total_pages":1,"results":[{"id":11,"title":"Aurora QA","release_date":"2021-01-01"}]}"""));
        }
        if(path.EndsWith("/11/images"))return Task.FromResult(Json("""{"posters":[{"file_path":"/english.jpg","iso_639_1":"en","vote_count":50,"width":300},{"file_path":"/portuguese.jpg","iso_639_1":"pt","vote_count":1,"width":300}]}"""));
        if(path.EndsWith("/11"))
        {
            if(q.Contains("language=en-US"))return Task.FromResult(Json("""{"id":11,"title":"Aurora QA","overview":"Synthetic English synopsis.","poster_path":null,"release_date":"2021-01-01"}"""));
            return Task.FromResult(Json("""{"id":11,"title":"Aurora QA","original_title":"Aurora Original","overview":"","poster_path":null,"release_date":"2021-01-01","runtime":90,"genres":[{"name":"Drama"}],"vote_count":8,"vote_average":7.5}"""));
        }
        return Task.FromResult(new HttpResponseMessage(HttpStatusCode.NotFound));
    }
}
