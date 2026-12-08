"""A question that asks two things: split at "and" before a second question; the second part's he/she/her/his get the name."""
import json
import re
import sys

ASK = r"(?:what(?:'s| is| was| were| are| did| do| does)?|when(?:'s| is| was| does| did| will| am| do)?|where(?:'s| is)?|who(?:'s| is| has| owes)?|whose|which|how(?: much| many| often| do| did| does)?|why|is|are|was|were|do|does|did|have|has|can|could|will|am)"
SPLIT = re.compile(r"\s*,?\s+and\s+(?=" + ASK + r"\b)", re.I)
START = re.compile(r"^(?:[^:]*:\s*)?" + ASK + r"\b", re.I)
NAME = re.compile(r"\b(?:Dr\.? )?[A-Z][a-z]+(?:'s)?\b")
NOT_NAMES = {"I", "What", "When", "Where", "Who", "Which", "How", "Why", "Is", "Are", "Was", "Do", "Does", "Did", "Have", "Has",
             "Can", "Will", "Am", "I'm", "Wi", "Fi", "NHS", "November", "January", "February", "June", "March", "Kemp", "Town",
             "Halcyon", "Argos", "Waitrose", "Mum", "Mum's"}
OBJ_NEXT = {"back", "for", "on", "at", "to", "about", "", "and", "the", "a", "an", "last", "yesterday", "today", "tomorrow", "anything"}


def people(text):
    out = []
    for m in NAME.finditer(text):
        w = m.group(0).removesuffix("'s")
        if w not in NOT_NAMES and m.start() > 0:
            out.append(w)
    return list(dict.fromkeys(out))


def resolve(part, name):
    def sub(m):
        w = m.group(1).lower(); nxt = (m.group(2) or "").lower()
        if w in ("his", "her") and nxt not in OBJ_NEXT:
            return f"{name}'s" + (" " + m.group(2) if m.group(2) else "")
        return name + (" " + m.group(2) if m.group(2) else "")
    return re.sub(r"\b(he|him|his|she|her)\b(?:\s+(\w+))?", sub, part, flags=re.I)


def split(text):
    m = SPLIT.search(text)
    if not m:
        return None
    left, right = text[:m.start()].strip(" ,"), text[m.end():].strip()
    if not START.search(left) or len(left.split()) < 3 or len(right.split()) < 3:
        return None
    names = people(left)
    if len(names) == 1:
        right = resolve(right, names[0])
    return left + "?", right[0].upper() + right[1:]


if __name__ == "__main__":
    rows = [json.loads(l) for f in sys.argv[1:] for l in open(f) if l.strip()]
    for r in rows:
        t = r.get("text") or r.get("question")
        s = split(t)
        if s or len(r["agents"]) > 1:
            print(f"{r['id']:4} {'+'.join(r['agents']):18} {'SPLIT' if s else 'whole':5} {s if s else t}")
