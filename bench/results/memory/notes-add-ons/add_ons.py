"""Ask's notes answers: what leaving out add-on sentences ("You also…", "This also…") does, on saved answers.

Reads the phone's saved LFM3 answers and their labels (each false phrase and each off-question phrase, read against
Maya's notes), drops the sentences that have "also" among their first four words, and counts per answer: key points
kept and false phrases left. As the app does it (`Verifier.addOns`): sentences end at . ! ? but not after a title or
an initial ("Dr. Okafor"), the first sentence is never left out, a question that asks two things is left as it is, and
an answer with no citation left is "not found". No model call.
Usage: python3 add_ons.py prompts.jsonl labels.json testdata/maya
"""
import json
import re
import sys

prompts, labels, maya = sys.argv[1], json.load(open(sys.argv[2])), sys.argv[3]
qs = {}
for f in ["notes_questions", "notes_questions_heldout", "notes_questions_heldout2"]:
    for l in open(f"{maya}/{f}.jsonl"):
        q = json.loads(l)
        qs[q["question"]] = q
SPLIT = re.compile(r'(?<=[.!?])(?<!\bDr\.)(?<!\bMr\.)(?<!\bMs\.)(?<!\bMrs\.)(?<!\bSt\.)(?<!\b[A-Z]\.)\s+')
ASK = (r"(?:what(?:'s| is| was| were| are| did| do| does| will)?|when(?:'s| is| was| does| did| will| am| do)?|"
       r"where(?:'s| is)?|who(?:'s| is| has| owes)?|whose|which|how(?: much| many| often| long| do| did| does)?|why|is|are|was|were|"
       r"do|does|did|have|has|can|could|will|am)")
TWO = re.compile(r"\s*,?\s+and\s+(?=" + ASK + r"\b)", re.I)
CITE = re.compile(r"\[\d{1,2}]")
SPACES = re.compile(r"[\s   ]+")


def add_on(s):
    words = re.findall(r"[A-Za-z']+", s)[:4]
    return any(w.lower() == "also" for w in words)


def points(q, text):
    said = SPACES.sub("", text.lower())
    return sum(any(SPACES.sub("", alt) in said for alt in kp.lower().split("|")) for kp in q["key_points"])


rows = [json.loads(l) for l in open(prompts)]
t = {"kp": 0, "kp_before": 0, "kp_after": 0, "false_before": 0, "false_after": 0, "off_before": 0, "off_after": 0, "n": 0,
     "dropped": 0, "dropped_false": 0, "dropped_off": 0}
others = []
for r in rows:
    q = qs[r["question"]]
    if not q["answerable"]:
        continue
    lab = labels.get(q["id"], {})
    sents = SPLIT.split(r["answer"].strip())
    two = bool(TWO.search(q["question"]))
    out = [] if two else [s for s in sents[1:] if add_on(s)]
    before, after = r["answer"], " ".join(s for s in sents if s not in out)
    if not CITE.search(after):
        after = ""
        print(f"{q['id']}: no citation left: not found")
    fb = [p for p in lab.get("false", []) if p in before]
    fa = [p for p in lab.get("false", []) if p in after]
    ob = [p for p in lab.get("off", []) if p in before]
    oa = [p for p in lab.get("off", []) if p in after]
    assert len(fb) == len(lab.get("false", [])) and len(ob) == len(lab.get("off", [])), (q["id"], lab)
    t["n"] += 1
    t["kp"] += len(q["key_points"])
    pb, pa = points(q, before), points(q, after)
    t["kp_before"] += pb
    t["kp_after"] += pa
    t["false_before"] += bool(fb)
    t["false_after"] += bool(fa)
    t["off_before"] += bool(ob)
    t["off_after"] += bool(oa)
    for s in out:
        t["dropped"] += 1
        if any(p in s for p in lab.get("false", [])):
            t["dropped_false"] += 1
        elif any(p in s for p in lab.get("off", [])):
            t["dropped_off"] += 1
        else:
            others.append((q["id"], s))
    mark = "" if pa == pb else f"  key points {pb} -> {pa}"
    print(f"{q['id']:<4} false: {'yes' if fb else 'no'} -> {'yes' if fa else 'no'}{mark}{'  (asks two things: left as it is)' if two else ''}")
print()
print(f"answers {t['n']}: key points {t['kp_before']}/{t['kp']} -> {t['kp_after']}/{t['kp']}; "
      f"stating something false {t['false_before']} -> {t['false_after']}; with something off the question {t['off_before']} -> {t['off_after']}")
print(f"sentences left out {t['dropped']}: false {t['dropped_false']}, off the question {t['dropped_off']}, neither {len(others)}")
for i, s in others:
    print(f"  {i}: {s}")
