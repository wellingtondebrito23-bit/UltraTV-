using System.IO.Compression;
using Microsoft.Data.Sqlite;
namespace UltraCine.Windows;

internal sealed record TitleRow(long Id,string Category,string Group,string Name,int Episodes,int Seasons);
internal sealed record SourceRow(long Id,long TitleId,string Name,int Season,int Episode,string Url);
internal sealed class Catalog
{
    const long MaxDatabaseBytes=512*1024*1024;
    readonly string path;
    public Catalog(string path) { this.path=path; }
    public bool Ready=>File.Exists(path);
    public string Fingerprint(){using var stream=File.OpenRead(path);return Convert.ToHexString(System.Security.Cryptography.SHA256.HashData(stream)).ToLowerInvariant();}
    private SqliteConnection Open()
    {
        if(!Ready)throw new InvalidOperationException("Catálogo não importado.");
        var c=new SqliteConnection(new SqliteConnectionStringBuilder{DataSource=path,Mode=SqliteOpenMode.ReadOnly,Pooling=false}.ToString());
        c.Open();
        using var command=c.CreateCommand();
        command.CommandText="PRAGMA query_only=ON; PRAGMA trusted_schema=OFF;";
        command.ExecuteNonQuery();
        return c;
    }
    public void Import(string archive)
    {
        Directory.CreateDirectory(Path.GetDirectoryName(path)!);
        string temp=path+"."+Guid.NewGuid().ToString("N")+".tmp";
        try
        {
            using(var zip=ZipFile.OpenRead(archive))
            {
                if(zip.Entries.Count!=1 || zip.Entries[0].FullName!="catalog.sqlite" || zip.Entries[0].Length<4096 || zip.Entries[0].Length>MaxDatabaseBytes)
                    throw new InvalidDataException("Formato do catálogo inválido.");
                using var reader=zip.Entries[0].Open();using var output=new FileStream(temp,FileMode.CreateNew,FileAccess.Write,FileShare.None);
                var buffer=new byte[65536];int n;long count=0;
                while((n=reader.Read(buffer))>0){count+=n;if(count>MaxDatabaseBytes)throw new InvalidDataException();output.Write(buffer,0,n);}
                if(count!=zip.Entries[0].Length)throw new InvalidDataException();
            }
            var probe=new Catalog(temp);
            using(var c=probe.Open())
            {
                using var check=c.CreateCommand();check.CommandText="PRAGMA quick_check";if(!Equals(check.ExecuteScalar(),"ok"))throw new InvalidDataException("Banco inválido.");
                using var schema=c.CreateCommand();schema.CommandText="SELECT count(*) FROM sqlite_master WHERE type='table' AND name IN ('titles','items','meta')";
                if(Convert.ToInt64(schema.ExecuteScalar())!=3)throw new InvalidDataException("Esquema incompatível.");
                using var sample=c.CreateCommand();sample.CommandText="SELECT id,category,group_name,title,sort_key,episode_count,season_count FROM titles LIMIT 1";using var r=sample.ExecuteReader();if(!r.Read())throw new InvalidDataException("Catálogo vazio.");
            }
            using(var c=probe.Open())
            {
                using var check=c.CreateCommand();check.CommandText="SELECT id,title_id,name,season,episode,url FROM items LIMIT 1";using var r=check.ExecuteReader();if(!r.Read())throw new InvalidDataException("Sem fontes.");
            }
            File.Move(temp,path,true);
        }
        finally { if(File.Exists(temp))File.Delete(temp); }
    }
    public (long Titles,long Sources) Counts()
    {
        using var c=Open();using var cmd=c.CreateCommand();cmd.CommandText="SELECT (SELECT COUNT(*) FROM titles),(SELECT COUNT(*) FROM items)";using var r=cmd.ExecuteReader();r.Read();return(r.GetInt64(0),r.GetInt64(1));
    }
    public string[] Categories()
    {
        using var c=Open();using var cmd=c.CreateCommand();cmd.CommandText="SELECT DISTINCT category FROM titles ORDER BY category";using var r=cmd.ExecuteReader();
        var a=new List<string>();while(r.Read())a.Add(r.GetString(0));return a.ToArray();
    }
    public List<TitleRow> List(string category,string search,int page,IReadOnlyCollection<long>? restrict=null,int pageSize=30)
    {
        if(page<0||pageSize<1||pageSize>60)throw new ArgumentOutOfRangeException();
        if(restrict is {Count:0})return new();
        using var c=Open();using var cmd=c.CreateCommand();
        var conditions=new List<string>();
        if(category!="Início"&&category!="Todos"){conditions.Add("category=$category");cmd.Parameters.AddWithValue("$category",category);}
        if(!string.IsNullOrWhiteSpace(search))
        {
            // sort_key is the normalized name in the original Android index.
            var q=TextRules.Normalize(search);
            string escape(string x)=>x.Replace("\\","\\\\").Replace("%","\\%").Replace("_","\\_");
            if(q.Length>0)
            {
                conditions.Add("(sort_key LIKE $normalized ESCAPE '\\' OR title LIKE $text ESCAPE '\\')");
                cmd.Parameters.AddWithValue("$normalized","%"+escape(q)+"%");
            }
            else conditions.Add("title LIKE $text ESCAPE '\\'");
            cmd.Parameters.AddWithValue("$text","%"+escape(search.Trim())+"%");
        }
        if(restrict!=null)
        {
            var ids=restrict.Take(500).ToArray();var keys=new List<string>();
            for(int i=0;i<ids.Length;i++){string k="$id"+i;keys.Add(k);cmd.Parameters.AddWithValue(k,ids[i]);}
            conditions.Add("id IN ("+string.Join(",",keys)+")");
        }
        cmd.CommandText="SELECT id,category,group_name,title,episode_count,season_count FROM titles"+(conditions.Count>0?" WHERE "+string.Join(" AND ",conditions):"")+" ORDER BY sort_key,id LIMIT $limit OFFSET $offset";
        cmd.Parameters.AddWithValue("$limit",pageSize);cmd.Parameters.AddWithValue("$offset",(long)page*pageSize);
        using var r=cmd.ExecuteReader();var list=new List<TitleRow>();while(r.Read())list.Add(ReadTitle(r));return list;
    }
    public List<TitleRow> AllTitles()
    {
        using var c=Open();using var cmd=c.CreateCommand();cmd.CommandText="SELECT id,category,group_name,title,episode_count,season_count FROM titles ORDER BY id";
        using var r=cmd.ExecuteReader();var rows=new List<TitleRow>();while(r.Read())rows.Add(ReadTitle(r));return rows;
    }
    public TitleRow? Find(long id)
    {
        using var c=Open();using var cmd=c.CreateCommand();cmd.CommandText="SELECT id,category,group_name,title,episode_count,season_count FROM titles WHERE id=$id";cmd.Parameters.AddWithValue("$id",id);using var r=cmd.ExecuteReader();return r.Read()?ReadTitle(r):null;
    }
    static TitleRow ReadTitle(SqliteDataReader r)=>new(r.GetInt64(0),r.GetString(1),r.GetString(2),r.GetString(3),r.GetInt32(4),r.GetInt32(5));
    public List<SourceRow> Sources(long id)
    {
        using var c=Open();using var cmd=c.CreateCommand();cmd.CommandText="SELECT id,title_id,name,season,episode,url FROM items WHERE title_id=$id ORDER BY season,episode,id LIMIT 10000";cmd.Parameters.AddWithValue("$id",id);
        using var r=cmd.ExecuteReader();var list=new List<SourceRow>();while(r.Read())list.Add(new(r.GetInt64(0),r.GetInt64(1),r.GetString(2),r.GetInt32(3),r.GetInt32(4),r.GetString(5)));return list;
    }
    internal static bool AllowedUrl(string url)
    {
        return url.Length<=8192 && Uri.TryCreate(url,UriKind.Absolute,out var uri) && (uri.Scheme=="https"||uri.Scheme=="http") && !string.IsNullOrEmpty(uri.Host) && string.IsNullOrEmpty(uri.UserInfo) && !url.Any(char.IsControl);
    }
}
internal static class TextRules
{
    public static string Normalize(string s)
    {
        var b=new System.Text.StringBuilder();foreach(char c in s.Normalize(System.Text.NormalizationForm.FormD))
            if(System.Globalization.CharUnicodeInfo.GetUnicodeCategory(c)!=System.Globalization.UnicodeCategory.NonSpacingMark)b.Append(char.IsLetterOrDigit(c)?char.ToLowerInvariant(c):' ');
        return System.Text.RegularExpressions.Regex.Replace(b.ToString(),@"\s+"," ").Trim();
    }
}
