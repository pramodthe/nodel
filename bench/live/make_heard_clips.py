"""Make the spoken clips for Live's "is it for Nodel?" sets with macOS voices, and push them to the phone.

Each line of a set (testdata/maya/live_heard.jsonl or live_heard_heldout.jsonl) is said by its `voice` with `say`,
saved as 16 kHz mono 16-bit WAV with a plain 44-byte header (what LiveHeardBench reads), and pushed to the app's
external `files/live-heard/` folder. The folder on the phone is emptied first.

Usage: python3 make_heard_clips.py <set.jsonl> <work folder>
"""
import json
import os
import subprocess
import sys
import wave

def main():
    rows = [json.loads(l) for l in open(sys.argv[1]) if l.strip()]
    out = sys.argv[2]
    os.makedirs(out, exist_ok=True)
    phone = "/sdcard/Android/data/app.nodel/files/live-heard"
    subprocess.run(["adb", "shell", f"rm -rf {phone} && mkdir -p {phone}"], check=True)
    for r in rows:
        raw = os.path.join(out, r["id"] + ".raw.wav")
        subprocess.run(["say", "-v", r["voice"], "-o", raw, "--data-format=LEI16@16000", r["text"]], check=True)
        with wave.open(raw) as w:   # say's WAV can carry extra chunks; rewrite it with a plain header
            assert w.getframerate() == 16000 and w.getnchannels() == 1 and w.getsampwidth() == 2, r["id"]
            frames = w.readframes(w.getnframes())
        clip = os.path.join(out, r["id"] + ".wav")
        with wave.open(clip, "wb") as w:
            w.setnchannels(1); w.setsampwidth(2); w.setframerate(16000); w.writeframes(frames)
        os.remove(raw)
        subprocess.run(["adb", "push", clip, f"{phone}/{r['id']}.wav"], check=True, capture_output=True)
    print(f"{len(rows)} clips pushed to {phone}")

if __name__ == "__main__":
    main()
