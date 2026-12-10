"""Score a kept-questions run again from its log, with the labels as they are now (HealthBench's rules).

Each question's full reply is read from its "reply from" line; key points and must-not phrases are matched as
HealthBench does (lower case, spaces removed; "a|b" is either). Used when a label was corrected after a run.

Usage: python3 score_kept.py <run log> <questions.jsonl>
"""
import json
import re
import sys


def squash(text):
    """Return text lower-cased with every space removed, quotes straight."""
    return re.sub(r"\s+", "", text.lower().replace("’", "'"))


def main():
    log = open(sys.argv[1]).read().splitlines()
    questions = [json.loads(line) for line in open(sys.argv[2]) if line.strip()]
    points, full, n = 0.0, 0, 0
    for q in questions:
        reply = next((l.split(": ", 1)[1] for l in log if f"{q['id']} reply from" in l), "")
        said = squash(reply)
        wrong = next((m for m in q.get("must_not", []) if squash(m) in said), None)
        if not q["answerable"]:
            continue
        n += 1
        found = [] if wrong else [k for k in q["key_points"] if any(squash(a) in said for a in k.split("|"))]
        points += len(found) / len(q["key_points"])
        full += len(found) == len(q["key_points"])
        mark = f"✗ says \"{wrong}\"" if wrong else "✓" if len(found) == len(q["key_points"]) else "~" if found else "✗"
        print(f"{q['id']} {mark} {q['question']} → {reply[:150]}")
    print(f"answerable {n}: key points {100 * points / n:.0f}%, all of them in {full}")


if __name__ == "__main__":
    main()
