"""Quoted answers: d1 picks the sentence of the user's notes that answers, instead of LFM3 rewording them.

For each recorded Ask prompt (the phone's numbered notes for that question), every sentence of those notes is a
candidate; the ones sharing a word with the question are offered to d1, with "none of these". The answer is the chosen
sentence in the second person, with the sentence before it when it starts with he/she/they/it.
Usage: python3 quote.py notes-prompts.jsonl notes-prompts-heldout.jsonl
"""
import json
import re
import sys
import urllib.request

URL = "http://127.0.0.1:9932/v1/systemone"
QS = {}
for f in ["/Users/pramodthebe/Desktop/neo4j/brain2/testdata/maya/notes_questions.jsonl", "/Users/pramodthebe/Desktop/neo4j/brain2/testdata/maya/notes_questions_heldout.jsonl"]:
    for l in open(f):
        if l.strip():
            r = json.loads(l); QS[r["question"]] = r
STOP = set("a an the i me my you your is are was were did do does what when where who whom which how why to of in on at for and or with about it its this that there have has had will would can could should be been am from by as so if".split())
YOU = [("I'm", "you're"), ("I am", "you are"), ("I was", "you were"), ("I've", "you've"), ("I'll", "you'll"), ("I'd", "you'd"),
       ("myself", "yourself"), ("mine", "yours"), ("my", "your"), ("me", "you"), ("I", "you")]


def to_you(t):
    for a, b in YOU:
        t = re.sub(r"(?<![\w'])" + re.escape(a) + r"(?![\w'])", b, t, flags=0 if a.startswith("I") else re.I)
    return t[:1].upper() + t[1:]


def sentences(text):
    out = []
    for p in re.split(r"(?<=[.!?])\s+", text.strip()):
        if out and re.search(r"\b(?:Dr|Mr|Mrs|Ms|Prof|[A-Z])\.$", out[-1]):
            out[-1] += " " + p
        elif p.strip():
            out.append(p.strip())
    return out


def words(t):
    return {w for w in re.findall(r"[a-z0-9']+", t.lower()) if w not in STOP and len(w) > 2}


def stem(w):
    return re.sub(r"(?:ing|ed|es|s)$", "", w)


def d1(question, options):
    crit = {f"s{i}": o for i, o in enumerate(options)}
    crit["none"] = "None of these sentences answers the question."
    body = json.dumps({"state": f"Question: {question}", "questions": {"c": {"type": "choice",
        "instructions": "Which sentence from the user's notes answers the question?", "criteria": crit}}}).encode()
    r = json.load(urllib.request.urlopen(urllib.request.Request(URL, body, {"Content-Type": "application/json"}), timeout=120))
    return r["answers"]["c"]["probabilities"]


def has(q, text):
    t = re.sub(r"\s+", "", text.lower().replace("’", "'"))
    return all(any(re.sub(r"\s+", "", a) in t for a in k.lower().split("|")) for k in q["key_points"])


right = n = refused = unans = 0
for f in sys.argv[1:]:
    for l in open(f):
        if not l.strip(): continue
        r = json.loads(l); q = QS.get(r["question"])
        if q is None: continue
        src = re.findall(r'^\[(\d+)\] \((\d{4}-\d{2}-\d{2})[^)]*\) "(.*)"$', r["prompt"].split("Sources:\n", 1)[1].split("\n\nQuestion:")[0], re.M)
        cands = []
        for num, date, text in src:
            ss = sentences(text)
            for i, s in enumerate(ss):
                # A sentence that leans on the one before ("He asked me…") is offered with it.
                full = (ss[i - 1] + " " + s) if i > 0 and re.match(r"(?i)^(he|she|they|it|his|her|their)\b", s) else s
                cands.append((int(num), date, full))
        qw = {stem(w) for w in words(q["question"])}
        scored = sorted(cands, key=lambda c: -len(qw & {stem(w) for w in words(c[2])}))
        offer = [c for c in scored if qw & {stem(w) for w in words(c[2])}][:12] or scored[:12]
        p = d1(q["question"], [c[2][:300] for c in offer])
        best = max(p, key=p.get)
        if best == "none" or p[best] < 0.3:
            answer = "NOT_FOUND"
        else:
            num, date, s = offer[int(best[1:])]
            answer = f"“{to_you(s)}” [{num}] (your note of {date})"
        ok = (answer == "NOT_FOUND") if not q["answerable"] else (answer != "NOT_FOUND" and has(q, answer))
        if q["answerable"]: n += 1; right += ok
        else: unans += 1; refused += ok
        print(f"{'✓' if ok else '✗'} {q['id']} {q['question']}\n    {best} {p[best]:.2f}: {answer[:260]}")
print(f"\nanswerable: all key points in {right}/{n}; not in the notes: said so in {refused}/{unans}")
