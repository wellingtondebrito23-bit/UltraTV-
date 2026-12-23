#!/usr/bin/env python3
"""UI-only ADB smoke test. Intended for a freshly booted Android TV emulator."""
import subprocess
import time
import xml.etree.ElementTree as ET

PACKAGE = "br.com.ultratv.nativeapp.qa084"
PRIMARY = ("TV ao vivo", "Filmes", "Séries", "Esportes", "Desenhos", "Animes")

def adb(*args):
    return subprocess.check_output(["adb", *args], text=True, timeout=30)

def nodes():
    raw = adb("shell", "uiautomator", "dump", "/sdcard/ultratv-qa.xml")
    xml = adb("shell", "cat", "/sdcard/ultratv-qa.xml")
    return list(ET.fromstring(xml[xml.index("<?xml"):]).iter("node"))

def nav_state(tree):
    nav = {e.attrib.get("text"): e.attrib for e in tree if e.attrib.get("package")==PACKAGE and e.attrib.get("text") in PRIMARY and e.attrib.get("class")=="android.widget.Button"}
    return nav

def expect(focused, selected=None, timeout=30):
    deadline = time.monotonic() + timeout
    seen = {}
    while time.monotonic() < deadline:
        try:
            seen = nav_state(nodes())
            if focused in seen and seen[focused].get("focused")=="true":
                if selected is None or (selected in seen and seen[selected].get("selected")=="true"):
                    print("PASS:", focused, "selecionado:", selected or "(sem exigência)", flush=True)
                    return
        except (ValueError, ET.ParseError, subprocess.SubprocessError):
            pass
        time.sleep(0.5)
    raise AssertionError("Foco/seleção não encontrados: "+str({k:(v.get("focused"),v.get("selected")) for k,v in seen.items()}))

if __name__=="__main__":
    features = adb("shell","pm","list","features")
    assert "android.software.leanback" in features, "A imagem executada não é Android TV"
    adb("shell","am","force-stop",PACKAGE)
    adb("shell","am","start","-W","-n",PACKAGE+"/br.com.ultratv.nativeapp.MainActivity")
    expect("TV ao vivo","TV ao vivo")
    for target in ("Filmes","Séries","Esportes","Desenhos","Animes"):
        adb("shell","input","keyevent","KEYCODE_DPAD_RIGHT")
        expect(target)
    adb("shell","input","keyevent","KEYCODE_DPAD_CENTER")
    expect("Animes","Animes")
    adb("shell","input","keyevent","KEYCODE_DPAD_LEFT")
    expect("Desenhos","Animes")
    adb("shell","input","keyevent","KEYCODE_DPAD_CENTER")
    expect("Desenhos","Desenhos")
    print("PASS: controle direcional e abas reais na imagem Android TV")
