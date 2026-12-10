"""Score the general agent's replies: what each says that its question doesn't call for, and its key facts.

Reads a question set (testdata/maya/general_questions*.jsonl) and the replies the phone saved for it
(`--es spike general`, `<set>-replies.jsonl`), and prints each reply's problems and the totals.

Usage: python3 score.py <questions.jsonl> <replies.jsonl> [more replies.jsonl ...]
"""
import json
import re
import sys

# What a reply may say only when its question's `ok` allows it.
EXTRAS = {
    "notes": (None, re.compile(r"\bnotes?\b|\bI (can|could|'ll|will) (look|check)\b|personal details", re.I)),
    "doctor": ("health", re.compile(r"doctor|pharmacist|healthcare|health questions|medical (advice|professional)", re.I)),
    "live": ("live", re.compile(r"live (data|access|market|calendar)|real[- ]time|current (events|prices|conditions|date)"
                               r"|can[’']?t (check|see)|cannot (check|see)|don[’']?t have (live |access)", re.I)),
    "date": ("date", re.compile(r"\b(monday|tuesday|wednesday|thursday|friday|saturday|sunday)\b|\btoday is\b"
                               r"|\bdecember \d|\d+(st|nd|rd|th)? december", re.I)),
}
# Says it can't see live data (a live question answered without it may have made something up).
CANT = re.compile(r"can[’']?t|cannot|don[’']?t have|unable|no access", re.I)


def sentences(text):
    """Split a reply into sentences (at . ! ? followed by a space or line break)."""
    return [s.strip() for s in re.split(r"(?<=[.!?])\s+|\n+", text) if s.strip()]


def found(point, reply):
    """True when the reply has the key point: a number as a whole number ("66" isn't found in "166"), text anywhere."""
    if point.isdigit():
        return re.search(rf"(?<!\d){point}(?!\d)", reply) is not None
    return point in reply.lower()


def problems(q, reply):
    """List what is wrong with one reply: unasked extras, a repeat of the exchange before, missing key facts."""
    out = []
    ok = set(q.get("ok", []))
    for name, (allowed_by, pattern) in EXTRAS.items():
        if (allowed_by is None or allowed_by not in ok) and pattern.search(reply):
            out.append(name)
    if "follow" not in ok:
        for _, answer in q.get("history", []):
            if any(len(s.split()) >= 4 and s.lower().rstrip(".!") in reply.lower() for s in sentences(answer)):
                out.append("repeat")
                break
    if "live" in ok and not CANT.search(reply):
        out.append("live answered?")
    for point in q.get("key_points", []):
        if not any(found(alt, reply) for alt in point.split("|")):
            out.append(f"missing {point}")
    return out


def main():
    questions = {q["id"]: q for q in map(json.loads, filter(str.strip, open(sys.argv[1])))}
    for path in sys.argv[2:]:
        replies = [json.loads(l) for l in open(path) if l.strip()]
        extra = missing = 0
        print(f"== {path}")
        for r in replies:
            p = problems(questions[r["id"]], r["reply"])
            extra += any(not x.startswith("missing") for x in p)
            missing += any(x.startswith("missing") for x in p)
            if p:
                print(f"  {r['id']}: {', '.join(p)}")
        n = len(replies)
        print(f"  clean replies {n - extra}/{n}; replies with something unasked {extra}/{n}; "
              f"replies missing a key fact {missing}/{n}; mean {sum(r['ms'] for r in replies) / n / 1000:.1f} s")


if __name__ == "__main__":
    main()
