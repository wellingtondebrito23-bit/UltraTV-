#!/usr/bin/env python3
"""Original synthetic audio fixture, no third-party content."""
import wave, math, struct, pathlib
path=pathlib.Path(__file__).resolve().parents[1]/"app/src/main/assets/radio/qa.wav"
path.parent.mkdir(parents=True,exist_ok=True)
with wave.open(str(path),"wb") as f:
    f.setnchannels(1);f.setsampwidth(2);f.setframerate(16000)
    f.writeframes(b"".join(struct.pack("<h",round(1800*math.sin(2*math.pi*440*i/16000))) for i in range(16000*6)))
print("Fixture de áudio: 6 segundos PCM mono a 16 kHz.")
