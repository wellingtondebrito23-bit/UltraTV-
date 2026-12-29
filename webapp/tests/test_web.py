import hashlib, http.client, json, os, pathlib, sqlite3, sys, tempfile, threading, unittest, zipfile
sys.path.insert(0,str(pathlib.Path(__file__).resolve().parents[1]))
import server
from contextlib import closing
def fixture(root):
    p=root/'fixture.sqlite'
    with closing(sqlite3.connect(p)) as c:
        c.executescript('CREATE TABLE titles(id INTEGER PRIMARY KEY,category TEXT,group_name TEXT,title TEXT,sort_key TEXT,episode_count INTEGER,season_count INTEGER);CREATE TABLE items(id INTEGER PRIMARY KEY,title_id INTEGER,name TEXT,season INTEGER,episode INTEGER,url TEXT);CREATE TABLE meta(key TEXT,value TEXT);')
        c.executemany('INSERT INTO titles VALUES(?,?,?,?,?,?,?)',[(1,'Filmes','Drama','Aurora QA (L) (2021)','aurora qa l 2021',1,0),(2,'Séries','Aventura','Horizonte QA','horizonte qa',2,1),(3,'Animes','Animação','Vento QA','vento qa',1,0)])
        c.executemany('INSERT INTO items VALUES(?,?,?,?,?,?)',[(1,1,'Fonte de teste',0,0,'https://example.invalid/video.mp4'),(2,2,'Episódio de teste',1,1,'https://example.invalid/episode1.mp4'),(3,2,'Episódio de teste',1,2,'https://example.invalid/episode2.mp4'),(4,3,'Fonte de teste',0,0,'file:///private')])
        c.commit()
    archive=root/'fixture.ucatalog'
    with zipfile.ZipFile(archive,'w',zipfile.ZIP_DEFLATED) as z:z.write(p,'catalog.sqlite')
    return archive
class TestWeb(unittest.TestCase):
    def setUp(self):
        self.tmp=tempfile.TemporaryDirectory();self.root=pathlib.Path(self.tmp.name);self.desktop=self.root/'Windows';self.profile=self.root/'Web'
        archive=fixture(self.root);db=server.prepare_db(archive,self.profile,self.desktop,False);self.lib=server.Library(db,self.profile,self.desktop);self.s=server.create_server(self.lib);self.t=threading.Thread(target=self.s.serve_forever,daemon=True);self.t.start();self.cookie=''
    def tearDown(self):self.s.shutdown();self.s.server_close();self.t.join();self.tmp.cleanup()
    def request(self,method,path,data=None,auth=True,origin=True,host=None):
        con=http.client.HTTPConnection('127.0.0.1',self.s.server_port,timeout=10);headers={'Host':host or self.s.origin.removeprefix('http://')}
        if auth and self.cookie:headers['Cookie']=self.cookie
        if method=='POST':
            headers['Content-Type']='application/json';headers['X-UC-Action']='1'
            if origin:headers['Origin']=self.s.origin
        con.request(method,path,body=json.dumps(data).encode() if data is not None else None,headers=headers);r=con.getresponse();raw=r.read();status=r.status
        cookie=r.getheader('Set-Cookie')
        if cookie:self.cookie=cookie.split(';')[0]
        con.close()
        try:result=json.loads(raw)
        except:result=raw
        return status,result
    def login(self):self.assertEqual(self.request('POST','/api/session',{'key':self.s.key})[0],200)
    def test_auth(self):
        self.assertEqual(self.request('GET','/api/catalog')[0],401)
        self.assertEqual(self.request('GET','/',host='example.invalid')[0],403)
        self.assertEqual(self.request('POST','/api/session',{'key':'wrong'})[0],403)
        self.assertEqual(self.request('POST','/api/session',{'key':self.s.key},origin=False)[0],403)
        self.login()
        self.assertEqual(self.request('GET','/api/status')[1]['total'],3)
        self.assertEqual(self.request('POST','/api/favorite',{'title':1,'active':True},origin=False)[0],403)
    def test_catalog(self):
        self.login();r=self.request('GET','/api/catalog?q=aurora')[1];self.assertEqual(r['total'],1);self.assertIn('Aurora',r['items'][0]['name']);self.assertNotIn('example.invalid',json.dumps(r))
        self.assertEqual(self.request('GET','/api/catalog?q=%25_')[1]['total'],0)
        d=self.request('GET','/api/title?id=2')[1];self.assertEqual(len(d['sources']),2);self.assertNotIn('url',d['sources'][0])
        self.assertEqual(self.request('GET','/api/title?id=3')[1]['sources'],[])
        self.assertEqual(self.request('POST','/api/play',{'title':1,'source':2})[0],404)
        self.assertEqual(self.request('POST','/api/play',{'title':1,'source':1})[1]['url'],'https://example.invalid/video.mp4')
        self.assertEqual(self.request('POST','/api/play',{'title':3,'source':4})[0],404)
    def test_state(self):
        self.login();self.assertEqual(self.request('POST','/api/favorite',{'title':2,'active':True})[0],200)
        self.assertEqual(self.request('GET','/api/catalog?category=Favoritos')[1]['total'],1)
        self.assertEqual(self.request('POST','/api/progress',{'title':2,'source':2,'position':10,'duration':100})[0],200)
        self.assertEqual(self.request('GET','/api/title?id=2')[1]['recent']['position'],10)
        self.assertEqual(self.request('POST','/api/intro',{'title':2,'start':10,'end':35,'auto':True})[0],200)
        self.assertEqual(self.request('GET','/api/title?id=2')[1]['intro']['end'],35)
        other=server.Library(self.lib.db,self.profile,self.desktop);self.assertIn(2,other.state['favorites'])
        self.assertEqual(other.state['recent']['2']['source'],2)
    def test_metadata(self):
        self.assertEqual(server.clean(self.lib.one(1)),('Aurora QA','2021','movie'))
        self.assertEqual(server.clean(self.lib.one(3))[2],'tv')
        pages=[{'total_pages':1,'page':1,'results':[{'id':1,'title':'Aurora QA','release_date':'2021-01-01'},{'id':2,'title':'Aurora QA','release_date':'2022-01-01'}]}]
        self.assertEqual(server.TMDB.match(('Aurora QA','2021','movie'),pages),(1,'matched'))
        self.assertEqual(server.TMDB.match(('Aurora QA','','movie'),pages),(0,'ambiguous'))
        calls=[];self.lib.tmdb.token='synthetic_test_credential_no_real_key_1234'
        def fake(path,token,image):
            calls.append((path,bool(token),image))
            if image:return b'\xff\xd8\xffTEST\xff\xd9'
            if path=='configuration':return {'images':{'secure_base_url':'https://image.tmdb.org/t/p/'}}
            if path.startswith('search/'):return pages[0]
            if path.startswith('movie/1?'):return {'id':1,'title':'Aurora QA','overview':'Sinopse sintética','poster_path':'/test.jpg','release_date':'2021-01-01','genres':[{'name':'Drama'}]}
            raise ValueError()
        self.lib.tmdb.transport=fake;self.assertTrue(self.lib.tmdb.validate())
        m=self.lib.tmdb.lookup(self.lib.one(1));self.assertEqual(m['tmdb'],1);self.assertTrue(m['poster']);self.assertTrue(m['synopsis']);self.assertFalse(any(auth for _,auth,image in calls if image))
        count=len(calls);self.assertEqual(self.lib.tmdb.lookup(self.lib.one(1))['tmdb'],1);self.assertEqual(len(calls),count)
        self.login();self.assertEqual(self.request('GET','/api/poster?id=1')[0],200)
        self.assertNotIn('synthetic_test_credential',json.dumps(self.request('GET','/api/status')[1]))
    def test_dpapi(self):
        if os.name!='nt':self.skipTest('DPAPI only Windows')
        self.desktop.mkdir(exist_ok=True);fake=b'synthetic_test_credential_no_real_key_1234'
        enc=server.dpapi(fake,True);self.assertNotIn(fake,enc);self.assertEqual(server.dpapi(enc),fake)
        (self.desktop/'tmdb.dpapi').write_bytes(enc);other=server.Library(self.lib.db,self.profile,self.desktop);self.assertEqual(other.tmdb.token,fake.decode());self.assertFalse((self.profile/'tmdb.dpapi').exists())
    def test_preferences(self):
        self.login();self.assertEqual(self.request('GET','/api/status')[1]['version'],server.VERSION)
        p={'speed':1.5,'volume':.45,'autoNext':True}
        self.assertEqual(self.request('POST','/api/preferences',p)[1],p)
        self.assertEqual(self.request('POST','/api/preferences',{'speed':9,'volume':.2,'autoNext':True})[0],400)
        self.assertEqual(self.request('POST','/api/preferences',{'speed':1,'volume':2,'autoNext':True})[0],400)
        self.assertEqual(self.request('POST','/api/preferences',{'speed':1,'volume':.3,'autoNext':'true'})[0],400)
        other=server.Library(self.lib.db,self.profile,self.desktop);self.assertEqual(other.preferences(),p)
    def test_progress_and_order(self):
        self.login()
        self.request('POST','/api/favorite',{'title':1,'active':True})
        self.request('POST','/api/favorite',{'title':2,'active':True})
        self.assertEqual([r['id'] for r in self.request('GET','/api/catalog?category=Favoritos')[1]['items']],[2,1])
        self.request('POST','/api/progress',{'title':2,'source':2,'position':4,'duration':10})
        self.assertEqual(self.request('GET','/api/title?id=2')[1]['recent']['position'],4)
        self.request('POST','/api/progress',{'title':2,'source':3,'position':5,'duration':10})
        self.request('POST','/api/progress',{'title':2,'source':2,'position':10,'duration':10})
        self.assertEqual(self.request('GET','/api/title?id=2')[1]['recent']['source'],3)
    def test_profile_lock(self):
        with server.ProfileLock(self.profile):
            with self.assertRaises(RuntimeError):
                with server.ProfileLock(self.profile):pass
        with server.ProfileLock(self.profile):pass
    def test_no_leaks(self):
        self.login();self.assertEqual(self.request('GET','/server.py')[0],404)
        self.assertEqual(self.request('GET','/catalog.ucatalog')[0],404)
        self.assertEqual(self.request('GET','/../server.py')[0],404)
        self.assertEqual(self.request('POST','/api/play',{'title':1,'source':1},auth=False)[0],401)
if __name__=='__main__':
    if len(sys.argv)>1 and sys.argv[1]=='--fixture':
        p=pathlib.Path(sys.argv[2]);p.mkdir(parents=True,exist_ok=True);print(fixture(p));sys.exit(0)
    unittest.main(verbosity=2)
