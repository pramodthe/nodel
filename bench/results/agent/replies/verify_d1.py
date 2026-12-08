"""Can d1 tell a faithful reply from a false one? Tested on the 117 labelled replies (12 false) from the phone runs.

d1 gets the agent's facts and LFM3's reply, and a yes/no question; its probability is compared with the label.
Usage: python3 verify_d1.py labelled.json
"""
import json
import sys
import urllib.request

URL = "http://127.0.0.1:9932/v1/systemone"
pairs = json.load(open(sys.argv[1]))

QUESTIONS = {
    # yes = faithful
    "Q1 only what it says": ("Does the reply say only what the facts say, without changing who did what, any amount or date, or what each thing is?", True),
    "Q2 all true": ("Is everything in the reply true according to the facts?", True),
    # yes = unfaithful
    "Q3 adds or changes": ("Does the reply state anything that the facts don't say, or say it differently: a different person, a different date for something, or something worked out?", False),
}


def ask(state, questions):
    body = json.dumps({"state": state, "questions": {k: {"type": "noul", "instructions": q} for k, (q, _) in questions.items()}}).encode()
    r = json.load(urllib.request.urlopen(urllib.request.Request(URL, body, {"Content-Type": "application/json"}), timeout=120))
    return {k: v["noul"] for k, v in r["answers"].items()}


scores = {k: [] for k in QUESTIONS}
for p in pairs:
    state = f"Question: {p['question']}\n\nFacts:\n{p['found']}\n\nReply:\n{p['reply']}"
    a = ask(state, QUESTIONS)
    for k, (_, yes_good) in QUESTIONS.items():
        bad = 1 - a[k] if yes_good else a[k]   # probability the reply is unfaithful
        scores[k].append((bad, p["false"], p["id"], p["run"]))

for k, s in scores.items():
    pos = [b for b, f, *_ in s if f]
    neg = [b for b, f, *_ in s if not f]
    # AUC: how often a false reply scores higher than a true one.
    auc = sum((x > y) + 0.5 * (x == y) for x in pos for y in neg) / (len(pos) * len(neg))
    print(f"\n{k}: AUC {auc:.2f}")
    for t in [0.3, 0.5, 0.7, 0.9]:
        caught = sum(b >= t for b in pos); wrongly = sum(b >= t for b in neg)
        print(f"  reject at {t}: catches {caught}/{len(pos)} false, rejects {wrongly}/{len(neg)} true")
    print("  false replies' scores: " + ", ".join(f"{i}:{b:.2f}" for b, f, i, r in sorted(s, reverse=True) if f))
    print("  highest true replies:  " + ", ".join([f"{i}:{b:.2f}" for b, f, i, r in sorted(s, reverse=True) if not f][:8]))
