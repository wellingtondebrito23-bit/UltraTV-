#!/usr/bin/env python3
"""Capture the original compiled APK on a clean Android emulator. No external media is requested."""
import pathlib,re,subprocess,time,xml.etree.ElementTree as ET
P="br.com.ultratv.nativeapp.qa103"
OUT=pathlib.Path("build/mobile-preview")
OUT.mkdir(parents=True,exist_ok=True)
def adb(*args, binary=False, timeout=35):
    return subprocess.check_output(["adb",*args],timeout=timeout,text=not binary)
def nodes():
    adb("shell","uiautomator","dump","/sdcard/ultratv-preview.xml")
    raw=adb("shell","cat","/sdcard/ultratv-preview.xml")
    return list(ET.fromstring(raw[raw.index("<?xml"):]).iter("node"))
def tap(label, prefix=False, scroll=False, nav=False):
    for attempt in range(5):
        for e in nodes():
            t=e.attrib.get("text",""); desc=e.attrib.get("content-desc","")
            if ((t.startswith(label) if prefix else t==label) or desc==label) and e.attrib.get("enabled")=="true":
                loc=list(map(int,re.findall(r"\d+",e.get("bounds",""))))
                if len(loc)==4 and loc[2]>loc[0] and loc[3]>loc[1]:
                    adb("shell","input","tap",str((loc[0]+loc[2])//2),str((loc[1]+loc[3])//2))
                    time.sleep(.7);print("TAP",label,flush=True);return
        if nav:
            adb("shell","input","swipe","280","105","55","105","500")
        elif scroll:
            adb("shell","input","swipe","160","540","160","180","400")
        time.sleep(.6)
    raise RuntimeError("Control not found: "+label)
def shot(name):
    time.sleep(.4)
    data=adb("exec-out","screencap","-p",binary=True)
    assert data.startswith(b'\x89PNG\r\n\x1a\n')
    (OUT/(name+".png")).write_bytes(data);print("CAPTURE",name,flush=True)
adb("shell","pm","clear",P)
adb("shell","cmd","window","user-rotation","lock","0")
adb("shell","am","start","-W","-n",P+"/br.com.ultratv.nativeapp.MainActivity")
time.sleep(2)
assert not any(e.get("text") in ("TV ao vivo","Rádios","Esportes") for e in nodes()),"Live/radio tabs must not exist"
labels=("Início","Filmes","Séries","Desenhos","Animes","Doramas")
visible={e.get("text") for e in nodes() if e.get("enabled")=="true" and (lambda b:len(b)==4 and b[2]>b[0] and b[3]>b[1])(list(map(int,re.findall(r"\d+",e.get("bounds","")))))}
assert all(label in visible for label in labels),"Categorias principais devem estar visíveis sem gesto"
print("PASS all six tabs visible without swipe",flush=True)
shot("01-inicio")
tap("Favoritos");shot("01b-favoritos");tap("Início");tap("Filmes")
shot("02-filmes")
tree=nodes()
def bounds(label):
    row=next(e for e in tree if e.attrib.get("text")==label and e.attrib.get("enabled")=="true")
    return list(map(int,re.findall(r"\d+",row.attrib["bounds"])))
first,second=bounds("Elephants Dream"),bounds("Tears of Steel")
assert first[2]>first[0] and second[2]>second[0],(first,second)
assert abs(first[1]-second[1])<8 and (first[2]<=second[0] or second[2]<=first[0]),(first,second)
print("PASS responsive poster grid, Elephants Dream + Tears of Steel",flush=True)
tap("Spring",scroll=True);shot("03-detalhe-filme")
adb("shell","input","keyevent","4");time.sleep(.5)
tap("Séries");shot("04-series");assert any(e.attrib.get("text","").startswith("Caminandes") and "1 temp. · 2 ep." in e.attrib.get("text","") for e in nodes()),"series compact label";print("PASS compact series metadata",flush=True)
tap("Caminandes",prefix=True);shot("05-episodios")
adb("shell","input","keyevent","4");time.sleep(.4)
tap("Desenhos",nav=True);shot("06-desenhos");tap("Big Buck Bunny");shot("07-detalhe-desenho");adb("shell","input","keyevent","4");time.sleep(.4)
tap("Doramas",nav=True);shot("07b-doramas");tap("Configurações");shot("10-configuracoes");tap("Testes do aparelho",scroll=True);tap("MP4 local")
# The built-in QA media is synthetic and is not an external film.
tap("Tela cheia")
adb("shell","cmd","window","user-rotation","lock","1")
time.sleep(1.4)
try:
    tap("Got it")
except Exception:
    pass
shot("08-player-paisagem-qa")
# Player surface can render after layout and decoder startup.
time.sleep(.8);shot("09-player-paisagem-qa")
adb("shell","cmd","window","user-rotation","free")
print("Screenshot capture complete",flush=True)
