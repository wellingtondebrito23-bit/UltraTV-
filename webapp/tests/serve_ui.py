"""Disposable UI test: synthetic sources and media only; both servers are loopback-only."""
from pathlib import Path
from http.server import SimpleHTTPRequestHandler,ThreadingHTTPServer
from contextlib import closing
import sys,threading,tempfile,sqlite3,zipfile,json
sys.path.insert(0,str(Path(__file__).resolve().parents[1]))
import server
FIX=Path(__file__).resolve().parent/'fixtures'
class Media(SimpleHTTPRequestHandler):
    def __init__(self,*a,**kw):super().__init__(*a,directory=str(FIX),**kw)
    def end_headers(self):
        self.send_header('Access-Control-Allow-Origin','*')
        super().end_headers()
    def log_message(self,*a):pass
    def do_GET(self):
        if self.path not in ('/sample.mp4','/sample.m3u8','/segment00.ts','/segment01.ts','/segment02.ts','/segment03.ts'):
            self.send_error(404);return
        super().do_GET()
if __name__=='__main__':
    with tempfile.TemporaryDirectory() as tmp:
        root=Path(tmp); media=ThreadingHTTPServer(('127.0.0.1',0),Media);mt=threading.Thread(target=media.serve_forever,daemon=True);mt.start()
        url=f'http://127.0.0.1:{media.server_port}'
        p=root/'fixture.sqlite'
        with closing(sqlite3.connect(p)) as c:
            c.executescript('CREATE TABLE titles(id INTEGER PRIMARY KEY,category TEXT,group_name TEXT,title TEXT,sort_key TEXT,episode_count INTEGER,season_count INTEGER);CREATE TABLE items(id INTEGER PRIMARY KEY,title_id INTEGER,name TEXT,season INTEGER,episode INTEGER,url TEXT);CREATE TABLE meta(key TEXT,value TEXT);')
            c.executemany('INSERT INTO titles VALUES(?,?,?,?,?,?,?)',[(1,'Filmes','Drama','Aurora QA','aurora qa',1,0),(2,'Séries','Aventura','Horizonte QA','horizonte qa',2,1),(3,'Animes','Animação','Vento QA','vento qa',1,0)])
            c.executemany('INSERT INTO items VALUES(?,?,?,?,?,?)',[(1,1,'Fonte MP4',0,0,url+'/sample.mp4'),(2,2,'Episódio 1 MP4',1,1,url+'/sample.mp4'),(3,2,'Episódio 1 HLS',1,1,url+'/sample.m3u8'),(4,2,'Episódio 2 MP4',1,2,url+'/sample.mp4'),(5,3,'Fonte MP4',0,0,url+'/sample.mp4')]);c.commit()
        archive=root/'fixture.ucatalog'
        with zipfile.ZipFile(archive,'w') as z:z.write(p,'catalog.sqlite')
        db=server.prepare_db(archive,root/'Web',root/'Windows',False);lib=server.Library(db,root/'Web',root/'Windows');app=server.create_server(lib)
        print(json.dumps({'url':app.origin+'/#key='+app.key}),flush=True)
        try:app.serve_forever()
        finally:app.server_close();media.shutdown();media.server_close();mt.join()
