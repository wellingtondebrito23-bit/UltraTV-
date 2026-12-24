#!/usr/bin/env python3
"""Create only synthetic offline QA catalog. Never reads user data."""
import sqlite3, tempfile, zipfile
from pathlib import Path
out = Path("app/src/main/assets/ultracine-private/catalog.ucatalog")
if out.exists():
    raise SystemExit("Refusing to overwrite an existing bundled catalog")
out.parent.mkdir(parents=True, exist_ok=True)
with tempfile.TemporaryDirectory() as d:
    p = Path(d) / "catalog.sqlite"
    with sqlite3.connect(p) as db:
        db.executescript("""
        PRAGMA user_version=1;
        CREATE TABLE titles(id INTEGER PRIMARY KEY,category TEXT,group_name TEXT,title TEXT,sort_key TEXT,episode_count INT,season_count INT);
        CREATE TABLE items(id INTEGER PRIMARY KEY,title_id INT,name TEXT,season INT,episode INT,url TEXT);
        CREATE TABLE meta(key TEXT PRIMARY KEY,value TEXT);
        INSERT INTO meta VALUES('format','UltraCine-catalog-v1');
        INSERT INTO titles VALUES(1,'Filmes','QA','Filme QA Integrado','filme qa integrado',1,0),(2,'Séries','QA','Série QA Integrada','serie qa integrada',2,1);
        INSERT INTO items VALUES(1,1,'Filme QA Integrado',0,0,'https://example.test/qa-film'),(2,2,'Episódio QA 1',1,1,'https://example.test/qa-series-1'),(3,2,'Episódio QA 2',1,2,'https://example.test/qa-series-2');
        """)
    with zipfile.ZipFile(out, "w", compression=zipfile.ZIP_DEFLATED) as z:
        z.write(p, "catalog.sqlite")
print("Synthetic embedded catalog: 2 titles, 3 sources; no user data")
