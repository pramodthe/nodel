"""Can d1 tell LFM3's false sentences from its true ones, given the notes each cites? A screen on the Mac.

Each sentence of LFM3's saved notes answers (prompts-2026-12-08.jsonl, labelled in labels-2026-12-08.json: the false
phrases of each answer) that cites a note goes to d1 (the phone's file, llama.cpp's systemone endpoint) as a yes-or-no
question, with the notes it cites: "Does the note say this?". Prints d1's probability of yes for each sentence and its
label (false: holds a labelled false phrase; off: true but not asked; true: neither).
Usage: python3 check.py prompts.jsonl labels.json testdata/maya > check.jsonl
"""
import json
import re
import sys
import urllib.request

URL = "http://127.0.0.1:9932/v1/systemone"
prompts, labels, maya = sys.argv[1], json.load(open(sys.argv[2])), sys.argv[3]
QS = {}
for f in ["notes_questions", "notes_questions_heldout", "notes_questions_heldout2"]:
    for l in open(f"{maya}/{f}.jsonl"):
        if l.strip():
            q = json.loads(l)
            QS[q["question"]] = q
CITE = re.compile(r"\[(\d{1,2})]")


def sentences(text):
    out = []
    for p in re.split(r"(?<=[.!?])\s+", text.strip()):
        if out and re.search(r"\b(?:Dr|Mr|Mrs|Ms|Prof|St|[A-Z])\.$", out[-1]):
            out[-1] += " " + p
        elif p.strip():
            out.append(p.strip())
    return out


def yes(state, question):
    body = json.dumps({"state": state, "questions": {"q": {"type": "noul", "instructions": question}}}).encode()
    r = json.load(urllib.request.urlopen(urllib.request.Request(URL, body, {"Content-Type": "application/json"}), timeout=120))
    return r["answers"]["q"]["noul"]


for l in open(prompts):
    r = json.loads(l)
    q = QS[r["question"]]
    if not q["answerable"]:
        continue
    lab = labels.get(q["id"], {})
    srcs = {int(m.group(1)): m.group(2) for m in (re.match(r'^\[(\d+)\] \([^)]*\) "(.*)"$', x) for x in r["prompt"].split("\n")) if m}
    for s in sentences(r["answer"]):
        cited = [int(n) for n in CITE.findall(s) if int(n) in srcs]
        claim = CITE.sub("", s).strip()
        # Quote dumps and leaked reasoning aren't claims about the user.
        if not cited or not claim or claim[0] in "\"“[" or len(claim) < 12:
            continue
        label = "false" if any(p in s for p in lab.get("false", [])) else "off" if any(p in s for p in lab.get("off", [])) else "true"
        state = "The user's diary notes (\"I\" in a note is the user):\n" + "\n".join(f"- {srcs[n][:600]}" for n in dict.fromkeys(cited))
        try:
            p = yes(state, f"Do the notes say this: \"{claim}\" (\"you\" is the user)?")
        except urllib.error.HTTPError as e:
            print(json.dumps({"id": q["id"], "error": e.read().decode()[:200]}), file=sys.stderr, flush=True)
            continue
        print(json.dumps({"id": q["id"], "label": label, "p": round(p, 3), "sentence": claim[:240]}, ensure_ascii=False), flush=True)
