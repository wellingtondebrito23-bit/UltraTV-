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
# AVI RGB24, uncompressed, with a moving synthetic color block. Standard library only.
import struct
def chunk(tag,payload):return tag+struct.pack('<I',len(payload))+payload+(b'\0' if len(payload)%2 else b'')
def lst(tag,payload):return chunk(b'LIST',tag+payload)
w,h,fps,frames=160,90,25,125
stride=(w*3+3)&~3
framebytes=stride*h
avih=struct.pack('<14I',1000000//fps,framebytes*fps,0,0x10,frames,0,1,framebytes,w,h,0,0,0,0)
strh=struct.pack('<4s4sIHHIIIIIIIIhhhh',b'vids',b'DIB ',0,0,0,0,1,fps,0,frames,framebytes,0xffffffff,framebytes,0,0,w,h)
strf=struct.pack('<IiiHHIIiiII',40,w,h,1,24,0,framebytes,0,0,0,0)
header=lst(b'hdrl',chunk(b'avih',avih)+lst(b'strl',chunk(b'strh',strh)+chunk(b'strf',strf)))
video=bytearray()
index=bytearray()
for t in range(frames):
 row=bytes([30,90,200])*(w//2)+bytes([180,120,40])*(w-w//2)
 block=bytearray((row+b'\0'*(stride-w*3))*h)
 x=t%(w-20)
 for y in range(25,65):
  start=y*stride+x*3;block[start:start+60]=bytes([220,220,220])*20
 index.extend(struct.pack('<4sIII',b'00db',0x10,4+len(video),len(block)))
 video.extend(chunk(b'00db',block))
body=b'AVI '+header+lst(b'movi',video)+chunk(b'idx1',index)
(out/'test.avi').write_bytes(b'RIFF'+struct.pack('<I',len(body))+body)
