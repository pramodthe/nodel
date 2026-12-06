"""Probe LFM3-Omni on the phone: read B16's document images and transcribe voice clips.

Talks to a llama.cpp server forwarded to 127.0.0.1:<port> (the lab's `lab-server.sh live`), sends each document
image with an OCR prompt and each WAV clip with a transcription prompt, and scores the answers against the true
text: word error rate (WER) and whether every amount, date, time and code survived. ML Kit's text for the same
documents (taken from Nodel's database) is scored the same way, for comparison.

Usage: python3 -I omni_probe.py <port> <label> <omni-dir> [max_side]
"""
import base64
import io
import json
import pathlib
import re
import subprocess
import sys
import time
import urllib.request

PORT, LABEL, ROOT = int(sys.argv[1]), sys.argv[2], pathlib.Path(sys.argv[3])
MAX_SIDE = int(sys.argv[4]) if len(sys.argv) > 4 else 1024

# B16's documents as drawn on 7 Dec 2026 (first page of each PDF), the reference for reading them.
REF = {
    "argos": "ARGOS\nBrighton Churchill Square\nKettle 1.7L stainless £32.00\nTOTAL £32.00\nVISA CONTACTLESS ****4417\nThank you for shopping with us\n22/11/2026 14:08",
    "lamp": "LIGHTHOUSE HOME STORE\n12 Kensington Gardens, Brighton\nDesk lamp LH-200 £24.99\nBulb E27 warm £3.50\nTOTAL £28.49\nCard payment\n14/11/2026",
    "warranty": "LIGHTHOUSE HOME STORE\n2-YEAR WARRANTY\nProduct: Desk lamp\nModel no: LH-200\nSerial number: 99812-B\nDate of purchase: 14/11/2026\nKeep this card with your proof of purchase.",
    "waitrose": "WAITROSE & PARTNERS\nWestern Road, Hove\nSourdough loaf £2.80\nFree range eggs x12 £3.95\nOat milk £1.90\nCherry tomatoes £2.10\nTOTAL £10.75\nVISA ****4417\n17/10/2026",
    "clinic": "Fernhill Neurology Clinic\nRoyal Sussex County Hospital · NHS Trust\n18 November 2026\nDear Ms Maya Hart,\nThank you for attending your annual review with Dr A. Okafor.\nYour seizures have been well controlled since March.\nPlease attend:\nBlood test: Thursday 17 December 2026 at 9:15\nOutpatients, Level 2, Barry Building\nPlease continue levetiracetam (Keppra) 500 mg twice daily.",
    "prescription": "BOOTS PHARMACY\nNorth Street, Brighton\nPRESCRIPTION — dispensed 20/11/2026\nPatient: Maya Hart\nLevetiracetam 500 mg tablets\nQuantity: 56\nTake one tablet twice daily\nRepeat medication — next due 18/12/2026",
    "ticket": "SOUTHERN\ne-ticket\nBrighton → London Victoria\nOff-Peak Return · Adult\nValid on 12 December 2026\nDeparture: Saturday 12 December 2026 08:12\nCoach C · Seat 42\nBooking reference: KX4T9P",
    "octopus": "Octopus Energy\nInvoice 4471 · 10 November 2026\nMaya Hart, Flat 3, 41 Ditchling Rise, Brighton\nElectricity 1 Oct – 31 Oct 2026 £61.40\nGas 1 Oct – 31 Oct 2026 £22.80\nAmount due: £84.20\nDue date: 1 December 2026\nPaid by direct debit",
}
OCR_PROMPT = "Copy all the text in this image exactly as printed, line by line, keeping every number, date and symbol. Output only the text."
ASR_PROMPT = "Transcribe this recording exactly, word for word. Output only the words spoken."
KEY = re.compile(r"£\d+\.\d{2}|\d{1,2}/\d{1,2}/\d{4}|\d{1,2}:\d{2}|\b\d{1,2} [A-Z][a-z]+ \d{4}\b|\b[A-Z0-9]{5,}-?[A-Z0-9]*\b|\*{4}\d{4}")


def words(t):
    t = t.lower().replace("·", " ").replace("—", " ").replace("–", " ").replace("→", " ")
    return re.findall(r"[a-z0-9£.:/*&'-]+", t)


def norm_word(w):
    return w.strip(".,:;'-")


def wer(ref, hyp):
    r = [norm_word(w) for w in words(ref) if norm_word(w)]
    h = [norm_word(w) for w in words(hyp) if norm_word(w)]
    d = list(range(len(h) + 1))
    for i in range(1, len(r) + 1):
        prev, d[0] = d[0], i
        for j in range(1, len(h) + 1):
            cur = min(d[j] + 1, d[j - 1] + 1, prev + (r[i - 1] != h[j - 1]))
            prev, d[j] = d[j], cur
    return d[len(h)] / max(1, len(r))


def keys_kept(ref, hyp):
    keys = KEY.findall(ref)
    flat = re.sub(r"\s+", " ", hyp)
    kept = [k for k in keys if k in flat]
    return len(kept), len(keys), [k for k in keys if k not in kept]


def post(content, max_tokens):
    body = json.dumps({"messages": [{"role": "user", "content": content}], "temperature": 0, "max_tokens": max_tokens}).encode()
    req = urllib.request.Request(f"http://127.0.0.1:{PORT}/v1/chat/completions", body, {"Content-Type": "application/json"})
    t0 = time.time()
    with urllib.request.urlopen(req, timeout=300) as r:
        out = json.load(r)
    ms = int((time.time() - t0) * 1000)
    text = out["choices"][0]["message"].get("content") or ""
    text = text.split("</think>")[-1].strip()
    tm = out.get("timings", {})
    return text, ms, tm


def jpeg_b64(png, max_side):
    tmp = ROOT / f"_tmp_{max_side}.jpg"
    subprocess.run(["sips", "-Z", str(max_side), "-s", "format", "jpeg", "-s", "formatOptions", "85", str(png), "--out", str(tmp)],
                   check=True, capture_output=True)
    return base64.b64encode(tmp.read_bytes()).decode()


def main():
    mlkit = json.loads((ROOT / "mlkit.json").read_text())
    rows = []
    for key, ref in REF.items():
        img = jpeg_b64(ROOT / "docs" / f"{key}.png", MAX_SIDE)
        text, ms, tm = post([{"type": "image_url", "image_url": {"url": "data:image/jpeg;base64," + img}},
                             {"type": "text", "text": OCR_PROMPT}], 500)
        ml = mlkit[key].split("\n\nPage 2")[0].replace("Page 1\n", "")
        k, n, missing = keys_kept(ref, text)
        mk, mn, mmissing = keys_kept(ref, ml)
        rows.append({"kind": "doc", "key": key, "ms": ms, "wer": round(wer(ref, text), 3), "keys": f"{k}/{n}", "missing": missing,
                     "mlkit_wer": round(wer(ref, ml), 3), "mlkit_keys": f"{mk}/{mn}", "mlkit_missing": mmissing,
                     "prompt_ms": round(tm.get("prompt_ms", 0)), "tok_s": round(tm.get("predicted_per_second", 0), 1), "text": text})
        print(f"[{LABEL}] doc {key:12s} WER {rows[-1]['wer']:.3f} keys {k}/{n} {missing or ''} · ML Kit WER {rows[-1]['mlkit_wer']:.3f} keys {mk}/{mn} · {ms} ms ({rows[-1]['tok_s']} tok/s)", flush=True)
    for wav in sorted((ROOT / "audio").glob("*.wav")):
        ref = (ROOT / "audio" / (wav.stem + ".txt")).read_text().strip()
        b64 = base64.b64encode(wav.read_bytes()).decode()
        text, ms, tm = post([{"type": "input_audio", "input_audio": {"data": b64, "format": "wav"}},
                             {"type": "text", "text": ASR_PROMPT}], 300)
        rows.append({"kind": "voice", "key": wav.stem, "ms": ms, "wer": round(wer(ref, text), 3), "tok_s": round(tm.get("predicted_per_second", 0), 1), "text": text})
        print(f"[{LABEL}] voice {wav.stem:12s} WER {rows[-1]['wer']:.3f} · {ms} ms · {text[:110]}", flush=True)
    (ROOT / f"probe-{LABEL}.json").write_text(json.dumps(rows, indent=1, ensure_ascii=False))
    docs = [r for r in rows if r["kind"] == "doc"]; voice = [r for r in rows if r["kind"] == "voice"]
    med = lambda xs: sorted(xs)[len(xs) // 2]
    print(f"[{LABEL}] documents: mean WER {sum(r['wer'] for r in docs) / len(docs):.3f} (ML Kit {sum(r['mlkit_wer'] for r in docs) / len(docs):.3f}) · "
          f"keys {sum(int(r['keys'].split('/')[0]) for r in docs)}/{sum(int(r['keys'].split('/')[1]) for r in docs)} "
          f"(ML Kit {sum(int(r['mlkit_keys'].split('/')[0]) for r in docs)}/{sum(int(r['mlkit_keys'].split('/')[1]) for r in docs)}) · median {med([r['ms'] for r in docs])} ms")
    print(f"[{LABEL}] voice: mean WER {sum(r['wer'] for r in voice) / len(voice):.3f} · median {med([r['ms'] for r in voice])} ms")


if __name__ == "__main__":
    main()
