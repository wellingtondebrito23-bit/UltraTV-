"""UltraCine Web: loopback-only private library. Python standard library."""
from __future__ import annotations
import argparse, base64, ctypes, hashlib, hmac, http.cookies, json, mimetypes, os, pathlib, re, secrets, sqlite3, sys, threading, time, unicodedata, urllib.error, urllib.parse, urllib.request, webbrowser, zipfile, shutil
from contextlib import closing
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
ROOT=pathlib.Path(__file__).resolve().parent
WEB=ROOT/'web'
VERSION='1.1.0'
CATS=('Filmes','Séries','Infantil','Animes','Doramas')
MAX_DB=512*1024*1024
Q=r'(?:DUB(?:LADO)?|LEG(?:ENDADO)?|L|DUAL|4K|FHD|UHD|HD|HDR|1080P|720P|2160P|PT[- ]?BR|WEB[- ]?DL|BLURAY|HEVC|X26[45]|H26[45])'
TAG=rf'(?:\[{Q}(?:[ /+,-]+{Q})*\]|\({Q}(?:[ /+,-]+{Q})*\))'
PREF=re.compile(r'^\s*'+TAG+r'\s*',re.I); SUFF=re.compile(r'\s*'+TAG+r'\s*$',re.I)
YEAR=re.compile(r'\s*(?:\((19\d{2}|20\d{2})\)|\[(19\d{2}|20\d{2})\])\s*$')
EP=re.compile(r'\s+(?:[-–—:]\s*)?(?:S\d{1,3}\s*E\d{1,4}|T\d{1,3}\s*E\d{1,4})\s*$',re.I)
TOKEN=re.compile(r'^[A-Za-z0-9._-]{30,600}$')
POSTER=re.compile(r'^/[A-Za-z0-9_-]{1,160}\.(?:jpg|png|webp)$')
def normalize(s):
    return ' '.join(''.join(c.lower() if c.isalnum() else ' ' for c in unicodedata.normalize('NFD',s) if unicodedata.category(c)!='Mn').split())
def clean(row):
    name=row['name'].strip();year='';tv=row['seasons']>0 or row['category'] in ('Séries','Animes','Doramas')
    for _ in range(12):
        old=name;name=PREF.sub('',name).strip();name=SUFF.sub('',name).strip()
        if not year and (m:=YEAR.search(name)): year=m.group(1) or m.group(2);name=name[:m.start()].strip()
        if tv: name=EP.sub('',name).strip()
        if name==old:break
    if not normalize(name) or len(name)>240 or any(x in name for x in ('://','@','/','\\')) or any(ord(x)<32 for x in name):name=''
    return name,year,'tv' if tv else 'movie'
def atomic(path, data):
    path.parent.mkdir(parents=True,exist_ok=True);tmp=path.with_name(path.name+'.'+secrets.token_hex(6)+'.tmp')
    try:tmp.write_bytes(data);os.replace(tmp,path)
    finally:tmp.unlink(missing_ok=True)
def read_json(path,default=None):
    try:return json.loads(path.read_text(encoding='utf-8-sig'))
    except (OSError,ValueError):return default
def write_json(path,data):atomic(path,json.dumps(data,ensure_ascii=False,separators=(',',':')).encode())
def digest(path):
    with path.open('rb') as f:return hashlib.file_digest(f,'sha256').hexdigest()
def safe_url(value):
    if not isinstance(value,str) or len(value)>8192 or any(ord(c)<32 for c in value):return False
    try:
        u=urllib.parse.urlsplit(value)
        return u.scheme in ('http','https') and bool(u.hostname) and not u.username and not u.password
    except ValueError:return False
def dpapi(data,protect=False):
    if os.name!='nt':raise RuntimeError('DPAPI disponível somente no Windows.')
    from ctypes import wintypes
    class BLOB(ctypes.Structure):_fields_=[('cbData',wintypes.DWORD),('pbData',ctypes.POINTER(ctypes.c_ubyte))]
    buf=ctypes.create_string_buffer(data);inblob=BLOB(len(data),ctypes.cast(buf,ctypes.POINTER(ctypes.c_ubyte)));out=BLOB()
    crypt=ctypes.WinDLL('crypt32',use_last_error=True);kernel=ctypes.WinDLL('kernel32',use_last_error=True)
    f=crypt.CryptProtectData if protect else crypt.CryptUnprotectData
    f.argtypes=[ctypes.POINTER(BLOB),ctypes.c_void_p,ctypes.c_void_p,ctypes.c_void_p,ctypes.c_void_p,wintypes.DWORD,ctypes.POINTER(BLOB)]
    f.restype=wintypes.BOOL
    kernel.LocalFree.argtypes=[ctypes.c_void_p];kernel.LocalFree.restype=ctypes.c_void_p
    if not f(ctypes.byref(inblob),None,None,None,None,1,ctypes.byref(out)):raise OSError('Credencial local não pôde ser aberta.')
    try:return ctypes.string_at(out.pbData,out.cbData)
    finally:kernel.LocalFree(out.pbData)
class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self,*args,**kwargs):return None
class TMDB:
    def __init__(self,profile,native,desktop,fetch=None):
        self.cache=profile/'metadata';self.native=native/'metadata';self.cred=profile.parent.parent/'tmdb.dpapi';self.desktop=desktop/'tmdb.dpapi'
        self.cache.mkdir(parents=True,exist_ok=True);self.lock=threading.Lock();self.next=0;self.blocked=0;self.auth_failed=False
        self.token=None;self.transport=fetch;self.writes=0
        for p in(self.cred,self.desktop):
            try:
                t=dpapi(p.read_bytes()).decode()
                if TOKEN.fullmatch(t):self.token=t;break
            except Exception:pass
    def configured(self):return bool(self.token)
    @staticmethod
    def image_format(data):
        if data.startswith(b'\xff\xd8\xff') and data.endswith(b'\xff\xd9'):return 'image/jpeg'
        if data.startswith(b'\x89PNG\r\n\x1a\n'):return 'image/png'
        if data[:4]==b'RIFF' and data[8:12]==b'WEBP':return 'image/webp'
        return None
    def get(self,path,token=None,image=False):
        if time.monotonic()<self.blocked:raise RuntimeError('Aguarde o limite temporário do TMDB.')
        if self.auth_failed and not image:raise RuntimeError('Credencial rejeitada; valide novamente.')
        if image:
            if not POSTER.fullmatch(path):raise ValueError('Imagem inválida.')
            url='https://image.tmdb.org/t/p/w342'+path;limit=800_000
        else:
            if not re.fullmatch(r'(?:configuration|(?:search/(?:movie|tv)|(?:movie|tv)/\d+(?:/images)?)(?:\?.*)?)',path):raise ValueError('Rota TMDB inválida.')
            url='https://api.themoviedb.org/3/'+path;limit=1_500_000
        delay=self.next-time.monotonic()
        if delay>0:time.sleep(delay)
        self.next=time.monotonic()+.35
        if self.transport:return self.transport(path,token,image)
        headers={'Accept':'image/*' if image else 'application/json','User-Agent':'UltraCineWeb/1.1'}
        if not image and token:headers['Authorization']='Bearer '+token
        try:
            with urllib.request.build_opener(NoRedirect()).open(urllib.request.Request(url,headers=headers),timeout=12) as r:
                data=r.read(limit+1)
                if len(data)>limit:raise ValueError('Resposta excede limite.')
                return data if image else json.loads(data)
        except urllib.error.HTTPError as e:
            if e.code==429:
                try:seconds=max(60,min(86400,int(e.headers.get('Retry-After','60'))))
                except ValueError:seconds=60
                self.blocked=time.monotonic()+seconds
            if e.code in (401,403) and not image:self.auth_failed=True
            raise RuntimeError('TMDB indisponível ou limite atingido.') from None
    def validate(self,candidate=None):
        t=(candidate or self.token or '').strip()
        if t.lower().startswith('bearer '):t=t[7:].strip()
        if not TOKEN.fullmatch(t):return False
        with self.lock:
            self.auth_failed=False
            info=self.get('configuration',t)
            if info.get('images',{}).get('secure_base_url')!='https://image.tmdb.org/t/p/':return False
            if candidate:
                if os.name=='nt':atomic(self.cred,dpapi(t.encode(),True))
                self.token=t
            return True
    def cached(self,tid):
        # Web cache is independent; desktop QA2 cache remains read-only.
        for d in(self.cache,self.native):
            raw=read_json(d/f'{tid}.json',{})
            if not isinstance(raw,dict):continue
            if d==self.native:
                x={'tmdb':raw.get('Id',0),'name':raw.get('Name',''),'overview':raw.get('Description',''),'facts':raw.get('Facts',''),'notice':raw.get('Notice',''),'status':raw.get('Status',''),'time':raw.get('Timestamp',0),'synopsis':bool(raw.get('HasSynopsis',False))}
            else:x=raw.copy()
            try:
                if not isinstance(x.get('tmdb'),int):continue
                if not x.get('time'):continue
                p=d/f'{tid}-{x["tmdb"]}.jpg';x['poster']=bool(p.is_file() and p.stat().st_size<=800000 and self.image_format(p.read_bytes()))
                if not x['poster'] and x['tmdb']>0:x['poster']=False
                return {k:v for k,v in x.items() if k in ('tmdb','name','overview','facts','notice','status','time','synopsis','poster')}
            except OSError:continue
        return {}
    def poster(self,tid):
        x=self.cached(tid)
        if not x.get('poster'):return None
        for d in(self.cache,self.native):
            p=d/f'{tid}-{x["tmdb"]}.jpg'
            try:
                if p.stat().st_size>800000:continue
                data=p.read_bytes();mime=self.image_format(data)
                if mime:return mime,data
            except OSError:pass
        return None
    @staticmethod
    def match(query,pages):
        name,year,kind=query
        if not pages or not isinstance(pages[0].get('total_pages'),int):return 0,'unavailable'
        total=pages[0]['total_pages']
        if total==0 and pages[0].get('total_results')==0:return 0,'unmatched'
        if total>4:return 0,'ambiguous'
        if total!=len(pages) or total<1:return 0,'unavailable'
        found=set()
        for n,p in enumerate(pages,1):
            if p.get('page')!=n or p.get('total_pages')!=total or not isinstance(p.get('results'),list):return 0,'unavailable'
            for item in p['results']:
                i=item.get('id')
                if not isinstance(i,int) or i<=0:return 0,'unavailable'
                if item.get('adult'):continue
                names=(item.get('name',''),item.get('original_name','')) if kind=='tv' else (item.get('title',''),item.get('original_title',''))
                date=item.get('first_air_date' if kind=='tv' else 'release_date') or ''
                if normalize(name) in [normalize(v or '') for v in names] and (not year or date.startswith(year+'-')):found.add(i)
        return (next(iter(found)),'matched') if len(found)==1 else (0,'ambiguous' if len(found)>1 else 'unmatched')
    def search(self,q,language):
        name,year,kind=q
        args={'query':name,'language':language,'include_adult':'false'}
        if year:args['first_air_date_year' if kind=='tv' else 'year']=year
        path=f'search/{kind}?'+urllib.parse.urlencode(args)
        first=self.get(path+'&page=1',self.token);pages=[first];n=first.get('total_pages',0)
        if isinstance(n,int) and 1<n<=4:
            for i in range(2,n+1):pages.append(self.get(path+'&page='+str(i),self.token))
        return self.match(q,pages)
    def lookup(self,row,force=False):
        tid=row['id'];old=self.cached(tid);q=clean(row)
        if not self.token:return old or {'status':'disabled','notice':'Ative o TMDB nas configurações.'}
        if row['category'] not in CATS or not q[0]:return {'status':'ineligible','notice':'Título não elegível.'}
        if not force and old and old.get('status') in ('unmatched','ambiguous') and time.time()-old.get('time',0)<86400:return old
        if not force and old.get('poster') and old.get('synopsis') and time.time()-old.get('time',0)<7*86400:return old
        if not force and old.get('status')=='partial' and time.time()-old.get('time',0)<21600:return old
        with self.lock:
            try:
                old=self.cached(tid) or old
                age=time.time()-old.get('time',0)
                if not force and ((old.get('status') in ('unmatched','ambiguous') and age<86400) or (old.get('status')=='partial' and age<21600) or (old.get('poster') and old.get('synopsis') and age<7*86400)):return old
                if time.monotonic()<self.blocked or self.auth_failed:return old or {'status':'paused','notice':'TMDB pausado. Confira a conexão nas configurações.'}
                selected=old.get('tmdb',0) if old.get('tmdb',0)>0 and old.get('status') in ('matched','partial') else 0
                if not selected:
                    selected,status=self.search(q,'pt-BR')
                    if status=='unmatched':selected,status=self.search(q,'en-US')
                    if not selected:
                        data={'tmdb':0,'status':status,'time':int(time.time()),'notice':'Correspondência ambígua; revise no UltraCine Windows.' if status=='ambiguous' else 'Nenhuma correspondência exata.' if status=='unmatched' else 'Busca indisponível.'}
                        if status in ('ambiguous','unmatched'):write_json(self.cache/f'{tid}.json',data)
                        return data
                kind=q[2];detail=self.get(f'{kind}/{selected}?language=pt-BR',self.token)
                if detail.get('id')!=selected or detail.get('adult'):raise ValueError('Identidade inválida')
                name=detail.get('name' if kind=='tv' else 'title') or row['name'];overview=detail.get('overview') or '';poster=detail.get('poster_path') or '';notice=''
                if not overview or not POSTER.fullmatch(poster):
                    try:
                        other=self.get(f'{kind}/{selected}?language=en-US',self.token)
                        if other.get('id')==selected:
                            if not overview and other.get('overview'):overview=other['overview'];notice='Sinopse disponível em inglês.'
                            if not POSTER.fullmatch(poster):poster=other.get('poster_path') or ''
                    except Exception:pass
                if not POSTER.fullmatch(poster):
                    try:
                        images=self.get(f'{kind}/{selected}/images?include_image_language=pt,en,null',self.token).get('posters',[])
                        options=[v for v in images if POSTER.fullmatch(v.get('file_path') or '')]
                        options.sort(key=lambda x:({'pt':0,'en':1,None:2}.get(x.get('iso_639_1'),3),-int(x.get('vote_count') or 0)))
                        if options:poster=options[0]['file_path']
                    except Exception:pass
                p=self.cache/f'{tid}-{selected}.jpg';has=False
                if POSTER.fullmatch(poster):
                    try:
                        raw=self.get(poster,image=True)
                        if self.image_format(raw):atomic(p,raw);has=True;self.prune()
                    except Exception:pass
                if not has and old.get('tmdb')==selected and old.get('poster'):
                    old_image=self.poster(tid)
                    if old_image:atomic(p,old_image[1]);has=True
                if not overview and old.get('synopsis'):overview=old.get('overview','')
                genre=' / '.join(str(x.get('name','')) for x in detail.get('genres',[])[:4] if x.get('name'))
                year=(detail.get('first_air_date' if kind=='tv' else 'release_date') or '')[:4]
                facts=[x for x in [year,genre, str(detail['runtime'])+' min' if detail.get('runtime') else '', f'TMDB {detail["vote_average"]:.1f}/10' if detail.get('vote_count') and isinstance(detail.get('vote_average'),(int,float)) else '', f'{detail["number_of_seasons"]} temporadas' if kind=='tv' and detail.get('number_of_seasons') else ''] if x]
                data={'tmdb':selected,'name':name,'overview':overview or 'Sinopse ainda indisponível.','facts':' • '.join(facts),'notice':notice,'synopsis':bool(overview),'poster':has,'status':'matched' if has and overview else 'partial','time':int(time.time())}
                write_json(self.cache/f'{tid}.json',data);return data
            except Exception:return old or {'status':'unavailable','notice':'Consulta indisponível. Tente novamente mais tarde.'}
    def prune(self):
        self.writes+=1
        if self.writes%128!=1:return
        try:
            files=sorted(self.cache.glob('*.jpg'),key=lambda x:x.stat().st_mtime);total=sum(p.stat().st_size for p in files)
            if total>1024**3:
                for p in files:
                    if total<900*1024**2:break
                    total-=p.stat().st_size;p.unlink()
        except OSError:pass
class Library:
    def __init__(self,db,profile,desktop,fetch=None):
        self.db=db;self.profile=profile;self.desktop=desktop;self.lock=threading.RLock()
        self.fingerprint=digest(db);self.data=profile/'profiles'/self.fingerprint;self.native=desktop/'profiles'/self.fingerprint;self.data.mkdir(parents=True,exist_ok=True)
        self.file=self.data/'state.json';self.state=read_json(self.file,None)
        if not isinstance(self.state,dict):
            native=read_json(self.native/'state.json',{}) or {}
            self.state={'favorites':native.get('Favorites',[]),'recent':{},'intro':{}}
            for k,v in (native.get('Recent',{}) or {}).items():
                if isinstance(v,dict) and v.get('SourceId'):self.state['recent'][str(k)]={'source':v['SourceId'],'position':(v.get('Position',0) or 0)/1000,'duration':(v.get('Duration',0) or 0)/1000,'updated':v.get('Updated',0)}
            write_json(self.file,self.state)
        self.state.setdefault('preferences',{'speed':1,'volume':1,'autoNext':False})
        self.tmdb=TMDB(self.data,self.native,desktop,fetch)
        with closing(self.connect()) as c:
            self.counts={r[0]:r[1] for r in c.execute('SELECT category,count(*) FROM titles GROUP BY category')}
            self.sources=c.execute('SELECT count(*) FROM items').fetchone()[0]
    def connect(self):
        con=sqlite3.connect(self.db.resolve().as_uri()+'?mode=ro',uri=True,timeout=3);con.row_factory=sqlite3.Row
        con.execute('PRAGMA query_only=ON');con.execute('PRAGMA trusted_schema=OFF');return con
    @staticmethod
    def title(r):
        return {'id':r['id'],'category':r['category'],'group':r['group_name'],'name':r['title'],'episodes':r['episode_count'],'seasons':r['season_count']}
    def one(self,tid):
        with closing(self.connect()) as c:r=c.execute('SELECT * FROM titles WHERE id=?',(tid,)).fetchone()
        return self.title(r) if r else None
    def list(self,category,q,page):
        where=[];args=[];order='sort_key,id';order_args=[]
        if category in CATS:where.append('category=?');args.append(category)
        if category in ('Favoritos','Continuar assistindo'):
            with self.lock:
                if category=='Favoritos':ids=list(reversed(self.state.get('favorites',[])))
                else:ids=sorted(self.state.get('recent',{}),key=lambda k:self.state['recent'][k].get('updated',0),reverse=True)
            ids=ids[:500]
            # Keep newest watched/favorited items first, not alphabetical.
            order='CASE id '+' '.join('WHEN ? THEN '+str(i) for i in range(len(ids)))+' ELSE 999 END,id'
            order_args=list(ids)
            if not ids:return {'items':[],'total':0,'page':page}
            where.append('id IN ('+','.join('?' for _ in ids)+')');args+=ids
        if q:
            safe=lambda x:x.replace('\\','\\\\').replace('%','\\%').replace('_','\\_')
            if normalize(q):
                where.append("(sort_key LIKE ? ESCAPE '\\' OR title LIKE ? ESCAPE '\\')")
                args+=['%'+safe(normalize(q))+'%','%'+safe(q)+'%']
            else:
                where.append("title LIKE ? ESCAPE '\\'")
                args+=['%'+safe(q)+'%']
        clause=' WHERE '+' AND '.join(where) if where else ''
        with closing(self.connect()) as c:
            total=c.execute('SELECT count(*) FROM titles'+clause,args).fetchone()[0]
            rows=[self.title(r) for r in c.execute('SELECT * FROM titles'+clause+' ORDER BY '+order+' LIMIT 24 OFFSET ?',args+order_args+[page*24])]
        with self.lock:
            favorites=set(self.state.get('favorites',[]))
            for r in rows:r.update(meta=self.tmdb.cached(r['id']),favorite=r['id'] in favorites,recent=self.state.get('recent',{}).get(str(r['id'])))
        return {'items':rows,'total':total,'page':page}
    def detail(self,tid):
        row=self.one(tid)
        if not row:return None
        with closing(self.connect()) as c:items=c.execute('SELECT id,name,season,episode,url FROM items WHERE title_id=? ORDER BY season,episode,id LIMIT 10000',(tid,)).fetchall()
        row['sources']=[{'id':r['id'],'name':r['name'],'season':r['season'],'episode':r['episode']} for r in items if safe_url(r['url'])]
        row['meta']=self.tmdb.cached(tid)
        with self.lock:row['favorite']=tid in self.state.get('favorites',[]);row['recent']=self.state.get('recent',{}).get(str(tid));row['intro']=self.state.get('intro',{}).get(str(tid))
        return row
    def source(self,tid,sid):
        with closing(self.connect()) as c:r=c.execute('SELECT url FROM items WHERE title_id=? AND id=?',(tid,sid)).fetchone()
        return r[0] if r and safe_url(r[0]) else None
    def preferences(self):
        with self.lock:return dict(self.state.get('preferences',{}))
    def set_preferences(self,data):
        speed=data.get('speed');volume=data.get('volume');auto=data.get('autoNext')
        if type(speed) not in (float,int) or speed not in (.75,1,1.25,1.5,2) or type(volume) not in (float,int) or not 0<=volume<=1 or type(auto) is not bool:raise ValueError('Preferências inválidas.')
        with self.lock:
            self.state['preferences']={'speed':speed,'volume':volume,'autoNext':auto};write_json(self.file,self.state)
            return dict(self.state['preferences'])
    def change(self,action,data):
        tid=int(data.get('title',0))
        if not self.one(tid):raise ValueError('Título inválido.')
        with self.lock:
            if action=='favorite':
                fav=self.state.setdefault('favorites',[]);active=bool(data.get('active'))
                if active and tid not in fav and len(fav)<500:fav.append(tid)
                elif not active and tid in fav:fav.remove(tid)
            elif action=='progress':
                sid=int(data.get('source',0));p=float(data.get('position',0));d=float(data.get('duration',0))
                if not self.source(tid,sid) or not 0<=p<=d<=86400:raise ValueError('Progresso inválido.')
                recent=self.state.setdefault('recent',{});key=str(tid)
                if d-p<min(15,d*.06):
                    if recent.get(key,{}).get('source')==sid:recent.pop(key,None)
                elif p>=min(5,d*.15):recent[key]={'source':sid,'position':p,'duration':d,'updated':int(time.time())}
                if len(recent)>500:
                    for k in sorted(recent,key=lambda k:recent[k]['updated'])[:-500]:recent.pop(k,None)
            elif action=='intro':
                start=float(data.get('start',0));end=float(data.get('end',0))
                if not 0<=start<end<=1800:raise ValueError('Intervalo inválido.')
                self.state.setdefault('intro',{})[str(tid)]={'start':start,'end':end,'auto':bool(data.get('auto'))}
            write_json(self.file,self.state)
def prepare_db(archive,profile,desktop,use_desktop=True):
    profile.mkdir(parents=True,exist_ok=True)
    if use_desktop and (desktop/'catalog.sqlite').is_file():
        p=desktop/'catalog.sqlite'
    else:
        p=profile/'catalog.sqlite'
        if not p.exists():
            tmp=p.with_suffix('.tmp')
            try:
                with zipfile.ZipFile(archive) as z:
                    infos=z.infolist()
                    if len(infos)!=1 or infos[0].filename!='catalog.sqlite' or not 4096<=infos[0].file_size<=MAX_DB:raise ValueError('Catálogo incompatível.')
                    with z.open(infos[0]) as src,tmp.open('wb') as out:shutil.copyfileobj(src,out,1024*1024)
                with closing(sqlite3.connect(tmp.resolve().as_uri()+'?mode=ro',uri=True)) as c:
                    if c.execute('PRAGMA quick_check').fetchone()[0]!='ok':raise ValueError('Catálogo inválido.')
                os.replace(tmp,p)
            finally:tmp.unlink(missing_ok=True)
    if p.stat().st_size>MAX_DB:raise ValueError('Catálogo grande demais.')
    with closing(sqlite3.connect(p.resolve().as_uri()+'?mode=ro',uri=True)) as c:
        c.execute('PRAGMA trusted_schema=OFF')
        c.execute('SELECT id,title,category,group_name,sort_key,episode_count,season_count FROM titles LIMIT 1')
        c.execute('SELECT id,title_id,name,season,episode,url FROM items LIMIT 1')
    return p
class Handler(BaseHTTPRequestHandler):
    server_version='UltraCineWeb/1.1'
    def setup(self):
        super().setup();self.connection.settimeout(20)
    def log_message(self,*a):pass
    def send(self,status,data,mime='application/json',extra=None):
        if isinstance(data,(dict,list)):data=json.dumps(data,ensure_ascii=False,separators=(',',':')).encode()
        if isinstance(data,str):data=data.encode()
        self.send_response(status);self.send_header('Content-Type',mime);self.send_header('Content-Length',str(len(data)))
        self.send_header('X-Content-Type-Options','nosniff');self.send_header('Referrer-Policy','no-referrer');self.send_header('Cache-Control','no-store')
        self.send_header('X-Frame-Options','DENY');self.send_header('Cross-Origin-Resource-Policy','same-origin')
        self.send_header('Content-Security-Policy',"default-src 'self'; script-src 'self'; style-src 'self'; img-src 'self' blob: data:; media-src 'self' blob: http: https:; connect-src 'self' http: https:; worker-src 'self' blob:; object-src 'none'; frame-ancestors 'none'; base-uri 'none'; form-action 'self'")
        if extra:
            for k,v in extra.items():self.send_header(k,v)
        self.end_headers()
        try:self.wfile.write(data)
        except (BrokenPipeError,ConnectionResetError):pass
    def host_ok(self):
        return self.headers.get('Host')==self.server.origin.removeprefix('http://') and self.client_address[0]=='127.0.0.1'
    def auth(self):
        try:
            c=http.cookies.SimpleCookie();c.load(self.headers.get('Cookie',''));return 'ucsession' in c and hmac.compare_digest(c['ucsession'].value,self.server.cookie)
        except Exception:return False
    def body(self):
        if self.headers.get('Transfer-Encoding') or self.headers.get_content_type()!='application/json':raise ValueError('Formato inválido.')
        n=int(self.headers.get('Content-Length','0'))
        if not 0<n<=8192:raise ValueError('Requisição inválida.')
        return json.loads(self.rfile.read(n))
    def do_GET(self):
        if not self.host_ok():return self.send(403,{'error':'Host inválido.'})
        u=urllib.parse.urlsplit(self.path);path=u.path
        assets={'/':'index.html','/app.js':'app.js','/style.css':'style.css','/assets/hls.min.js':'assets/hls.min.js','/assets/tmdb-credit.png':'assets/tmdb-credit.png'}
        if path in assets:
            f=WEB/assets[path]
            if not f.is_file():return self.send(404,{'error':'Arquivo indisponível.'})
            m=mimetypes.guess_type(f.name)[0] or 'application/octet-stream';return self.send(200,f.read_bytes(),m)
        if not self.auth():return self.send(401,{'error':'Abra pelo iniciador do UltraCine.'})
        lib=self.server.library;args=urllib.parse.parse_qs(u.query)
        get=lambda key,default='':args.get(key,[default])[0]
        try:
            if path=='/api/status':return self.send(200,{'counts':lib.counts,'total':sum(lib.counts.values()),'sources':lib.sources,'tmdb':lib.tmdb.configured(),'hls':(WEB/'assets/hls.min.js').is_file(),'desktopCatalog':lib.db.parent==lib.desktop,'version':VERSION,'preferences':lib.preferences()})
            if path=='/api/catalog':return self.send(200,lib.list(get('category','Início'),get('q')[:200],max(0,min(10000,int(get('page','0'))))))
            if path=='/api/title':
                d=lib.detail(int(get('id','0')));return self.send(200,d) if d else self.send(404,{'error':'Título não encontrado.'})
            if path=='/api/poster':
                tid=int(get('id','0'));p=lib.tmdb.poster(tid) if lib.one(tid) else None
                return self.send(200,p[1],p[0]) if p else self.send(404,{'error':'Capa indisponível.'})
            return self.send(404,{'error':'Rota não encontrada.'})
        except (ValueError,TypeError,sqlite3.Error):return self.send(400,{'error':'Não foi possível concluir a consulta.'})
    def do_POST(self):
        if not self.host_ok() or self.headers.get('Origin')!=self.server.origin or self.headers.get('X-UC-Action')!='1':return self.send(403,{'error':'Origem inválida.'})
        try:
            data=self.body()
            if not isinstance(data,dict):raise ValueError()
        except Exception:return self.send(400,{'error':'Dados inválidos.'})
        if self.path=='/api/session':
            if isinstance(data.get('key'),str) and hmac.compare_digest(data['key'],self.server.key):
                return self.send(200,{'ok':True},extra={'Set-Cookie':f'ucsession={self.server.cookie}; HttpOnly; SameSite=Strict; Path=/'})
            return self.send(403,{'error':'Sessão inválida.'})
        if not self.auth():return self.send(401,{'error':'Abra pelo iniciador.'})
        lib=self.server.library
        try:
            if self.path=='/api/metadata':
                row=lib.one(int(data.get('title',0)))
                return self.send(200,lib.tmdb.lookup(row,bool(data.get('force')))) if row else self.send(404,{'error':'Título inexistente.'})
            if self.path=='/api/play':
                url=lib.source(int(data.get('title',0)),int(data.get('source',0)))
                return self.send(200,{'url':url}) if url else self.send(404,{'error':'Fonte inválida.'})
            if self.path=='/api/preferences':return self.send(200,lib.set_preferences(data))
            if self.path=='/api/tmdb':
                return self.send(200,{'valid':lib.tmdb.validate(data.get('token') if isinstance(data.get('token'),str) else None),'configured':lib.tmdb.configured()})
            if self.path in ('/api/favorite','/api/progress','/api/intro'):
                lib.change(self.path.rsplit('/',1)[1],data);return self.send(200,{'ok':True})
            if self.path=='/api/shutdown':
                self.send(200,{'ok':True});threading.Thread(target=self.server.shutdown,daemon=True).start();return
            return self.send(404,{'error':'Rota inexistente.'})
        except Exception:return self.send(400,{'error':'Não foi possível concluir. Confira os dados ou a conexão.'})
def create_server(lib,port=0):
    s=ThreadingHTTPServer(('127.0.0.1',port),Handler);s.daemon_threads=True;s.library=lib;s.origin=f'http://127.0.0.1:{s.server_port}';s.key=secrets.token_urlsafe(32);s.cookie=secrets.token_urlsafe(32);return s
class ProfileLock:
    def __init__(self,profile):
        self.path=profile/'web.lock';self.f=None
    def __enter__(self):
        self.path.parent.mkdir(parents=True,exist_ok=True)
        self.f=self.path.open('a+b')
        try:
            self.f.seek(0,2)
            if self.f.tell()==0:self.f.write(b'0');self.f.flush()
            self.f.seek(0)
            if os.name=='nt':
                import msvcrt
                msvcrt.locking(self.f.fileno(),msvcrt.LK_NBLCK,1)
            else:
                import fcntl
                fcntl.flock(self.f.fileno(),fcntl.LOCK_EX|fcntl.LOCK_NB)
        except OSError:
            self.f.close();self.f=None;raise RuntimeError('UltraCine Web já está aberto. Encerre a outra janela antes de iniciar novamente.') from None
        return self
    def __exit__(self,*args):
        if self.f:self.f.close()
def main():
    p=argparse.ArgumentParser();p.add_argument('--catalog',type=pathlib.Path,default=ROOT/'catalog.ucatalog');p.add_argument('--profile',type=pathlib.Path);p.add_argument('--desktop',type=pathlib.Path);p.add_argument('--port',type=int,default=0);p.add_argument('--no-browser',action='store_true');p.add_argument('--no-desktop',action='store_true');p.add_argument('--ready-file',type=pathlib.Path);a=p.parse_args()
    appdata=pathlib.Path(os.environ.get('LOCALAPPDATA',pathlib.Path.home()/'.local/share'))/'UltraCine'
    profile=a.profile or appdata/'Web';desktop=a.desktop or appdata/'Windows'
    lock=ProfileLock(profile)
    try:
        lock.__enter__()
        db=prepare_db(a.catalog,profile,desktop,not a.no_desktop);lib=Library(db,profile,desktop);server=create_server(lib,a.port)
        url=server.origin+'/#key='+server.key
        if a.ready_file:write_json(a.ready_file,{'origin':server.origin,'url':url})
        if not a.no_browser:webbrowser.open(url)
        print('UltraCine Web pronto no navegador. Mantenha esta janela aberta. Ctrl+C encerra.',flush=True)
        server.serve_forever()
    except KeyboardInterrupt:pass
    except RuntimeError as e:
        print(str(e) if 'já está aberto' in str(e) else 'Não foi possível abrir UltraCine Web.',flush=True);return 1
    except Exception:print('Não foi possível abrir UltraCine Web. Confira o catálogo e os arquivos do pacote.',flush=True);return 1
    finally:
        if 'server' in locals():server.server_close()
        lock.__exit__(None,None,None)
    return 0
if __name__=='__main__':sys.exit(main())
