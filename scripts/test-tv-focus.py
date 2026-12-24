#!/usr/bin/env python3
"""UI-only ADB smoke test. Intended for a freshly booted Android TV emulator."""
import subprocess
import time
import xml.etree.ElementTree as ET

PACKAGE = "br.com.ultratv.nativeapp.qa100"
PRIMARY = ("Início", "Filmes", "Séries", "Desenhos", "Animes", "Doramas")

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
    launcher=adb("shell","cmd","package","resolve-activity","--brief","-a","android.intent.action.MAIN","-c","android.intent.category.LEANBACK_LAUNCHER","-p",PACKAGE)
    assert PACKAGE in launcher and "MainActivity" in launcher, launcher
    started=adb("shell","am","start","-W","-a","android.intent.action.MAIN","-c","android.intent.category.LEANBACK_LAUNCHER","-p",PACKAGE)
    assert "Status: ok" in started,started
    print("PASS: launcher LEANBACK resolve e inicia o APK instalado",flush=True)
    expect("Início","Início")
    for target in ("Filmes","Séries","Desenhos","Animes","Doramas"):
        adb("shell","input","keyevent","KEYCODE_DPAD_RIGHT")
        expect(target)
    adb("shell","input","keyevent","KEYCODE_DPAD_CENTER")
    expect("Doramas","Doramas")
    adb("shell","input","keyevent","KEYCODE_DPAD_LEFT")
    expect("Animes","Doramas")
    adb("shell","input","keyevent","KEYCODE_DPAD_CENTER")
    expect("Animes","Animes")
    adb("shell","input","keyevent","KEYCODE_BACK")
    expect("Início","Início")
    assert not any(e.get("text") in ("TV ao vivo","Agenda","Rádios","Esportes","Carregar lista oficial • Brasil") for e in nodes()),"Live/radio tools unexpectedly visible"
    print("PASS: catálogo inicia em Início, sem TV ao vivo ou rádio",flush=True)
    adb("shell","input","keyevent","KEYCODE_DPAD_RIGHT")
    expect("Filmes","Início")
    adb("shell","input","keyevent","KEYCODE_DPAD_CENTER")
    expect("Filmes","Filmes")
    adb("shell","input","keyevent","KEYCODE_DPAD_DOWN")
    deadline=time.monotonic()+20
    while time.monotonic()<deadline:
        tree=nodes()
        if any(e.get("text") in ("Elephants Dream","Tears of Steel","Spring") and e.get("focused")=="true" for e in tree):break
        adb("shell","input","keyevent","KEYCODE_DPAD_DOWN");time.sleep(.4)
    else:raise AssertionError("Catálogo de filmes não recebeu foco do controle")
    print("PASS: pôster de filme acessível pelo DPAD",flush=True)
    print("PASS: controle direcional e abas reais na imagem Android TV")
