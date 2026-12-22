#!/usr/bin/env python3
"""Restores ONLY the original synthetic playback fixtures from verified QA APK 0.63.
No user files, application code, credentials or executable APK entries are extracted.
"""
from pathlib import Path
import argparse
import hashlib
import shutil
import tempfile
import zipfile

ROOT = Path(__file__).resolve().parent.parent / "app/src/main/assets/media"
EXPECTED = {
    'dash/chunk-stream0-00001.m4s': '898b952a625b8d21ff902b3cc3c7b8e3d1486bd1df8caaf94de06e18c5a56170',
    'dash/chunk-stream0-00002.m4s': '95a0e26aa6e0890a633039a96c1e5c66d0a0bf567f16e983a92a179a8b22ff96',
    'dash/chunk-stream0-00003.m4s': '3d40f0d5356ecde7336d6bb81008590ae04ba4c8d54bbc02741fbbc05289b885',
    'dash/chunk-stream1-00001.m4s': '0010b1f53088b4f3cc856fa96fe27d2d7849109e150bee6bd5904767bdf1755b',
    'dash/chunk-stream1-00002.m4s': '2ebe6bf960c164f0c556e9fb5e7b36826af127d5af74abe92aee9247d074d173',
    'dash/chunk-stream1-00003.m4s': 'ce406ff23f3daedf1627578f55d15b6ae47626a828a1369a655d2dbb716d0ac0',
    'dash/chunk-stream1-00004.m4s': '48b841c919154e0d439da34d1908ee020c1259971322e81bd0324b872ff373ed',
    'dash/init-stream0.m4s': 'a29e740a116212731af523ee5a8f74b8fff6285dc4ac279a5886649629963e0d',
    'dash/init-stream1.m4s': 'f356fba8c5f250bbdf5741f2dd84fd89b24d68f9dc099f7cfc080a7ecf9e6e26',
    'dash/manifest.mpd': '293abe4464e16504c570eb4d1ec5ddda452e2ebb7f228d2d3a5ae504c4933630',
    'hls/high.m3u8': 'd8c5f8fc5a6a261585eabde47b495ba6a4dc74d801074f0c3cf2b100b53e0aad',
    'hls/high00.ts': '5e7a987c4f93e864dadf3ae16d0ea6b7d7df1239e15fef7ed20cb4153352f16a',
    'hls/high01.ts': '9ba5e3c5ec3bcf9e5eb5841ba2f88dc4ede28487db28a2bac6ebe0eba72316f5',
    'hls/high02.ts': 'b98c365a2e9d384501683e89673036904ba873c03b5238f820edf8ccc5fd2cf8',
    'hls/low.m3u8': 'e0e820751265d965323a54dee164627662af082950a680fdffd85bf3205613b1',
    'hls/low00.ts': 'dc3eab660fdd6aefb9891fb83b191effcbcd7cbb7e9cc4882272d2c3dbc6b1f6',
    'hls/low01.ts': '92a0bd215f849af94aa7f832f291e93d45ef12449b160772a94a64b04e197b15',
    'hls/low02.ts': '99518b88df07971c9e8413b9916138b287e1a7f8c758addf151d6a27b6150896',
    'hls/master.m3u8': '3e07e21bf4289e558cbb97d981562cf089701bbdf87bb3bd236df5ad6cb785fb',
    'qa.mp4': '71ba271456be078f5c81cbb10425df812dbeb03fea3449c6bc2acc80f2690e55',
}

def validate(root):
    actual = {str(p.relative_to(root)) for p in root.rglob("*") if p.is_file()}
    if actual != set(EXPECTED):
        raise ValueError("Inventário de mídia diferente do fixture aprovado")
    for name, sha in EXPECTED.items():
        if hashlib.sha256((root / name).read_bytes()).hexdigest() != sha:
            raise ValueError("Hash inválido: " + name)

def restore(apk):
    ROOT.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix="ultratv-qa-", dir=ROOT.parent) as temp:
        candidate = Path(temp) / "media"
        candidate.mkdir()
        with zipfile.ZipFile(apk) as archive:
            for name in EXPECTED:
                item = archive.getinfo("assets/media/" + name)
                if item.file_size > 2_000_000:
                    raise ValueError("Fixture excede o tamanho esperado")
                data = archive.read(item)
                if hashlib.sha256(data).hexdigest() != EXPECTED[name]:
                    raise ValueError("Hash inválido: " + name)
                target = candidate / name
                target.parent.mkdir(parents=True, exist_ok=True)
                target.write_bytes(data)
        validate(candidate)
        if ROOT.exists():
            shutil.rmtree(ROOT)
        candidate.rename(ROOT)

if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument("--apk", type=Path)
    mode.add_argument("--check", action="store_true")
    args = parser.parse_args()
    try:
        if args.apk:
            restore(args.apk)
        validate(ROOT)
    except (OSError, ValueError, KeyError, zipfile.BadZipFile) as exc:
        parser.exit(1, "Fixture não validado: " + str(exc) + "\n")
    print("OK: " + str(len(EXPECTED)) + " arquivos sintéticos, todos com SHA-256 confirmado.")
