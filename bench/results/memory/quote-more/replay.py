"""Quoting more: what d1 would quote below its 0.7 bar, for the questions that went to LFM3.

The phone saves the prompt of every notes question that reached LFM3, i.e. every one where d1 was under 0.7 sure of a
sentence. This replays the quote step for them on the Mac with the phone's d1 file (llama.cpp's systemone endpoint):
the notes' sentences that share a stem with the question, as `AskEngine.candidates` offers them (at most 12, a sentence
that leans on the one before comes with it), and "none of these". It prints d1's best choice and its probability, and
whether the quote and LFM3's saved answer hold the question's key points.
Usage: python3 replay.py <prompt files…> > replay.txt
"""
import json
import re
import sys
import urllib.request

URL = "http://127.0.0.1:9932/v1/systemone"
MAYA = "/Users/pramodthebe/Desktop/neo4j/brain2/testdata/maya"
QS = {}
for f in ["notes_questions", "notes_questions_heldout", "notes_questions_heldout2", "notes_questions_heldout3",
          "notes_questions_heldout4", "notes_questions_heldout5"]:
    for l in open(f"{MAYA}/{f}.jsonl"):
        if l.strip():
            q = json.loads(l)
            QS[q["question"]] = q
STOP = set("the and you your what when where who whom which how why did does for with about this that there have has had "
           "will would can could should been from was were are its into after before then than she her his him they them".split())
LEANS = re.compile(r"^(?:he|she|they|it|his|her|their)\b|^(?:[a-z]+ed|told|gave|sent|lent|took|made|got|brought|bought|left|kept|paid|rang|showed) me\b", re.I)
YOU = [("I'm", "you're"), ("I am", "you are"), ("I was", "you were"), ("I've", "you've"), ("I'll", "you'll"), ("I'd", "you'd"),
       ("myself", "yourself"), ("mine", "yours"), ("my", "your"), ("me", "you"), ("I", "you")]


def stem(w):
    w = w[:-2] if w.endswith("'s") else w
    c = re.sub(r"(?:ing|ed|es|s)$", "", w)
    c = c if len(c) >= 3 else w
    c = re.sub(r"([b-df-hj-np-tv-z])\1$", r"\1", c)
    return c[:-1] if len(c) > 3 and c.endswith("e") else c


def stems(t):
    ws = [m.strip("'") for m in re.findall(r"[a-z0-9']+", t.lower().replace("’", "'"))]
    return {stem(w) for w in ws if len(w) > 2 and w not in STOP}


def sentences(text):
    out = []
    for p in re.split(r"(?<=[.!?])\s+|\n+", text.strip()):
        if out and re.search(r"\b(?:Dr|Mr|Mrs|Ms|Miss|Prof|[A-Z])\.$", out[-1]):
            out[-1] += " " + p
        elif p.strip():
            out.append(p.strip())
    return out


def candidates(question, sources, most=12):
    asked = stems(question)
    allc = []
    for n, text in sources:
        ss = sentences(text)
        for i, s in enumerate(ss):
            allc.append((n, ss[i - 1] + " " + s if i > 0 and LEANS.search(s) else s))
    scored = [(c, len(stems(c[1]) & asked)) for c in allc]
    scored = [x for x in scored if x[1] > 0]
    scored.sort(key=lambda x: -x[1])
    return [c for c, _ in scored[:most]]


def d1(question, options):
    crit = {f"s{i}": o[:300] for i, o in enumerate(options)}
    crit["none"] = "None of these sentences answers the question."
    body = json.dumps({"state": f"Question: {question}", "questions": {"c": {"type": "choice",
        "instructions": "Which sentence from the user's notes answers the question?", "criteria": crit}}}).encode()
    r = json.load(urllib.request.urlopen(urllib.request.Request(URL, body, {"Content-Type": "application/json"}), timeout=120))
    return r["answers"]["c"]["probabilities"]


def to_you(t):
    for a, b in YOU:
        t = re.sub(r"(?<![\w'])" + re.escape(a) + r"(?![\w'])", b, t, flags=0 if a.startswith("I") else re.I)
    return t[:1].upper() + t[1:]


def points(q, text):
    t = re.sub(r"[\s   ]+", "", text.lower().replace("’", "'"))
    return sum(any(re.sub(r"\s+", "", a) in t for a in k.lower().split("|")) for k in q["key_points"])


rows = []
for f in sys.argv[1:]:
    for l in open(f):
        r = json.loads(l)
        q = QS.get(r["question"])
        if not q:
            continue
        srcs = [(int(m.group(1)), m.group(2)) for m in (re.match(r'^\[(\d+)\] \([^)]*\) "(.*)"$', x) for x in r["prompt"].split("\n")) if m]
        offered = candidates(r["question"], srcs)
        if not offered:
            best, p, quote = "none", 1.0, ""
        else:
            try:
                probs = d1(r["question"], [s for _, s in offered])
            except urllib.error.HTTPError as e:
                print(json.dumps({"id": q["id"], "error": e.read().decode()[:300], "offered": len(offered),
                                  "chars": sum(len(s[:300]) for _, s in offered)}), file=sys.stderr, flush=True)
                continue
            best = max(probs, key=probs.get)
            p = probs[best]
            quote = "" if best == "none" else to_you(offered[int(best[1:])][1])
        row = {"id": q["id"], "question": r["question"], "answerable": q["answerable"], "kp": len(q["key_points"]),
               "best": best, "p": round(p, 2), "quote": quote, "quote_points": points(q, quote) if q["answerable"] else None,
               "llm_points": points(q, r["answer"]) if q["answerable"] else None, "llm": r["answer"][:300]}
        rows.append(row)
        print(json.dumps(row, ensure_ascii=False), flush=True)
