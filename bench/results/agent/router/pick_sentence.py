"""Which sentence of a notes answer answers the question? d1 chooses, against keeping the first sentence.

Replays the phone's whole replies (before the sentence rule) from notes-run1.txt and notes-heldout-before.txt.
Usage: python3 pick_sentence.py
"""
import json
import re
import urllib.request

URL = "http://127.0.0.1:9932/v1/systemone"
QS = {}
for f in ["/Users/pramodthebe/Desktop/neo4j/brain2/testdata/maya/notes_questions.jsonl", "/Users/pramodthebe/Desktop/neo4j/brain2/testdata/maya/notes_questions_heldout.jsonl"]:
    for l in open(f):
        if l.strip():
            r = json.loads(l); QS[r["id"]] = r


def sentences(text):
    parts = re.split(r'(?<=[.!?])["”’)]?\s+', text.strip())
    out = []
    for p in parts:
        if out and re.search(r"\b(?:Dr|Mr|Mrs|Ms|Prof|[A-Z])\.$", out[-1]):
            out[-1] += " " + p; continue
        lead = re.match(r"^(?:\[\d{1,2}]\s*)+", p)
        if out and lead:
            out[-1] += " " + lead.group(0).strip(); p = p[lead.end():].strip()
        if p: out.append(p)
    return out


def choose(question, ss):
    crit = {f"s{i}": s for i, s in enumerate(ss)}
    body = json.dumps({"state": f"Question: {question}", "questions": {"c": {"type": "choice",
        "instructions": "Which of these sentences answers the question?", "criteria": crit}}}).encode()
    r = json.load(urllib.request.urlopen(urllib.request.Request(URL, body, {"Content-Type": "application/json"}), timeout=120))
    p = r["answers"]["c"]["probabilities"]
    return int(max(p, key=p.get)[1:]), p


def has(q, text):
    t = re.sub(r"\s+", "", text.lower().replace("’", "'"))
    return all(any(re.sub(r"\s+", "", a) in t for a in k.lower().split("|")) for k in q["key_points"])


for f in ["notes-run1.txt", "notes-heldout-before.txt"]:
    for l in open(f):
        m = re.search(r"\] (\w+) reply from Ask: (.*)$", l)
        if not m: continue
        q = QS[m.group(1)]; ss = sentences(m.group(2))
        if len(ss) < 2 or not q["answerable"]: continue
        i, p = choose(q["question"], ss)
        print(f"{m.group(1)} {q['question']}\n   first: {'✓' if has(q, ss[0]) else '✗'} {ss[0][:150]}\n   d1 #{i} {p['s%d' % i]:.2f}: {'✓' if has(q, ss[i]) else '✗'} {ss[i][:150]}")
