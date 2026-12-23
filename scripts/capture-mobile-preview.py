#!/usr/bin/env python3
"""Capture the original compiled APK on a clean Android emulator. No external media is requested."""
import pathlib,re,subprocess,time,xml.etree.ElementTree as ET
P="br.com.ultratv.nativeapp.qa081"
OUT=pathlib.Path("build/mobile-preview")
OUT.mkdir(parents=True,exist_ok=True)
def adb(*args, binary=False, timeout=35):
    return subprocess.check_output(["adb",*args],timeout=timeout,text=not binary)
def nodes():
    adb("shell","uiautomator","dump","/sdcard/ultratv-preview.xml")
    raw=adb("shell","cat","/sdcard/ultratv-preview.xml")
    return list(ET.fromstring(raw[raw.index("<?xml"):]).iter("node"))
def tap(label, prefix=False, scroll=False):
    for attempt in range(5):
        for e in nodes():
            t=e.attrib.get("text","")
            if (t.startswith(label) if prefix else t==label) and e.attrib.get("enabled")=="true":
                loc=list(map(int,re.findall(r"\d+",e.get("bounds",""))))
                if len(loc)==4 and loc[2]>loc[0] and loc[3]>loc[1]:
                    adb("shell","input","tap",str((loc[0]+loc[2])//2),str((loc[1]+loc[3])//2))
                    time.sleep(.7);print("TAP",label,flush=True);return
        if scroll:
            adb("shell","input","swipe","450","1250","450","430","400")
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
shot("01-tv-ao-vivo")
tap("Filmes");shot("02-filmes")
tap("Spring");shot("03-detalhe-filme")
adb("shell","input","keyevent","4");time.sleep(.5)
tap("Séries");shot("04-series")
tap("Caminandes",prefix=True);shot("05-episodios")
adb("shell","input","keyevent","4");time.sleep(.4)
tap("Configurações");tap("Testes do aparelho",scroll=True);tap("MP4 local")
# The built-in QA media is synthetic and is not an external film.
try:
    tap("Tela cheia")
except Exception as e:
    print("Fullscreen action not in dump:",e,flush=True)
adb("shell","cmd","window","user-rotation","lock","1")
time.sleep(1.4)
shot("06-player-paisagem-qa")
# Player surface can render after layout and decoder startup.
time.sleep(.8);shot("07-player-paisagem-qa")
adb("shell","cmd","window","user-rotation","free")
print("Screenshot capture complete",flush=True)
