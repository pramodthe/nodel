"""Ask's notes answers: does putting back the "I" a diary sentence leaves out change who did what in LFM3's answers?

Diary sentences often have no subject: "Rang Daniel to say yes after all." LFM3 answered "Rang Daniel told you he'd
say yes after all". This replays the phone's saved prompts on the Mac with the phone's LFM3 file (temperature 0),
A as saved and B with "I" put back at the start of each such sentence of the notes ("I rang Daniel…"), leaves out
add-on sentences as the app does (add_ons.py), and writes both answers for reading.
Usage: python3 subjects.py prompts.jsonl testdata/maya out.json
"""
import json
import re
import sys
import urllib.request

URL = "http://127.0.0.1:9935/v1/chat/completions"
# Past forms that start Maya's subjectless sentences, and "need" ("Need to stop saying yes").
IRREGULAR = {"rang", "sent", "took", "woke", "slept", "lost", "told", "lent", "paid", "gave", "put", "set", "went", "bought",
             "ran", "fell", "felt", "said", "made", "got", "came", "met", "left", "found", "kept", "spent", "had", "need"}
START = re.compile(r"(^|[.!?]\s+)((?:(?:Finally|Also|Then|Just|finally|also|then|just)\s+)?)([A-Za-z]+)\b")


def verb(w):
    w = w.lower()
    return w in IRREGULAR or (len(w) >= 5 and w.endswith("ed"))


def restore(text):
    def sub(m):
        lead, adverb, word = m.group(1), m.group(2), m.group(3)
        if not verb(word):
            return m.group(0)
        if adverb:
            return f"{lead}{adverb}I {word.lower()}"
        return f"{lead}I {word.lower()}"
    return START.sub(sub, text)


def split(prompt):
    head, rest = prompt.split("Sources:\n", 1)
    sources, question = rest.rsplit("\n\nQuestion: ", 1)
    return head, sources.split("\n"), question


def restored(prompt):
    head, lines, question = split(prompt)
    lines = [re.sub(r'^(\[\d+\] \([^)]*\) )"(.*)"$', lambda m: m.group(1) + '"' + restore(m.group(2)) + '"', l) for l in lines]
    return head + "Sources:\n" + "\n".join(lines) + "\n\nQuestion: " + question


def ask(prompt):
    body = json.dumps({"messages": [{"role": "user", "content": prompt}], "temperature": 0, "max_tokens": 300}).encode()
    r = json.load(urllib.request.urlopen(urllib.request.Request(URL, body, {"Content-Type": "application/json"}), timeout=300))
    return r["choices"][0]["message"]["content"].split("</think>")[-1].strip()


SPLIT = re.compile(r'(?<=[.!?])(?<!\bDr\.)(?<!\bMr\.)(?<!\bMs\.)(?<!\bMrs\.)(?<!\bSt\.)(?<!\b[A-Z]\.)\s+')
ASK = (r"(?:what(?:'s| is| was| were| are| did| do| does| will)?|when(?:'s| is| was| does| did| will| am| do)?|"
       r"where(?:'s| is)?|who(?:'s| is| has| owes)?|whose|which|how(?: much| many| often| long| do| did| does)?|why|is|are|was|were|"
       r"do|does|did|have|has|can|could|will|am)")
TWO = re.compile(r"\s*,?\s+and\s+(?=" + ASK + r"\b)", re.I)


def without_add_ons(question, answer):
    sents = SPLIT.split(answer.strip())
    if TWO.search(question):
        return answer.strip()
    return " ".join([sents[0]] + [s for s in sents[1:] if not any(w.lower() == "also" for w in re.findall(r"[A-Za-z']+", s)[:4])])


if __name__ == "__main__":
    prompts, maya, out = sys.argv[1], sys.argv[2], sys.argv[3]
    qs = {}
    for f in ["notes_questions", "notes_questions_heldout", "notes_questions_heldout2"]:
        for l in open(f"{maya}/{f}.jsonl"):
            q = json.loads(l)
            qs[q["question"]] = q
    res = []
    for r in map(json.loads, open(prompts)):
        q = qs[r["question"]]
        if not q["answerable"]:
            continue
        a, b = ask(r["prompt"]), ask(restored(r["prompt"]))
        res.append({"id": q["id"], "question": q["question"], "A": without_add_ons(q["question"], a), "B": without_add_ons(q["question"], b)})
        print(q["id"], "same" if res[-1]["A"] == res[-1]["B"] else "differs", flush=True)
    json.dump(res, open(out, "w"), indent=1, ensure_ascii=False)
