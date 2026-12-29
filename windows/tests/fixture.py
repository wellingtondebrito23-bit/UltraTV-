"""Creates only synthetic catalog data for the public Windows build."""
import sqlite3, tempfile, zipfile, sys
from pathlib import Path
out=Path(sys.argv[1]);out.mkdir(parents=True,exist_ok=True)
with tempfile.TemporaryDirectory() as d:
 p=Path(d)/"catalog.sqlite";c=sqlite3.connect(p)
 c.executescript("""
 CREATE TABLE titles(id INTEGER PRIMARY KEY,category TEXT NOT NULL,group_name TEXT NOT NULL,title TEXT NOT NULL,sort_key TEXT NOT NULL,episode_count INTEGER NOT NULL,season_count INTEGER NOT NULL);
 CREATE TABLE items(id INTEGER PRIMARY KEY,title_id INTEGER NOT NULL,name TEXT NOT NULL,season INTEGER NOT NULL,episode INTEGER NOT NULL,url TEXT NOT NULL);
 CREATE TABLE meta(key TEXT PRIMARY KEY,value TEXT NOT NULL);
 CREATE INDEX titles_sort ON titles(category,sort_key);
 CREATE INDEX items_title ON items(title_id,season,episode);
 """)
 c.executemany("INSERT INTO titles VALUES(?,?,?,?,?,?,?)",[(1,"Filmes","QA","Aurora QA (2021)","aurora qa 2021",0,0),(2,"Séries","QA","Série QA","serie qa",2,1),(3,"Animes","QA","Animação QA","animacao qa",0,0)])
 c.executemany("INSERT INTO items VALUES(?,?,?,?,?,?)",[(1,1,"Fonte QA",0,0,"https://example.invalid/test.mp4"),(2,2,"Episódio 1",1,1,"https://example.invalid/1.mp4"),(3,2,"Episódio 2",1,2,"https://example.invalid/2.mp4"),(4,3,"Fonte QA",0,0,"https://example.invalid/3.mp4")])
 c.execute("INSERT INTO meta VALUES('version','1')");c.commit();c.close()
 with zipfile.ZipFile(out/'catalog.ucatalog','w',zipfile.ZIP_DEFLATED) as z:z.write(p,"catalog.sqlite")
