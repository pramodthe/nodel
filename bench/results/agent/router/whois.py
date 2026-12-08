"""The person card's sentence: today's prompt, and a retry that asks only what the person did, on Maya's notes.

LFM3 on the Mac (the phone's file, temperature 0). Usage: python3 whois.py <notes.jsonl>
"""
import json
import re
import sys
import urllib.request

URL = "http://127.0.0.1:9935/v1/chat/completions"
notes = sorted((json.loads(l) for l in open(sys.argv[1]) if l.strip()), key=lambda n: n["date"])
TITLES = {"dr", "mr", "mrs", "ms", "miss", "prof"}


def names(text, name):
    words = [w for w in re.findall(r"[a-z']+", name.lower()) if w not in TITLES]
    t = " " + re.sub(r"[^a-z0-9' ]", " ", text.lower()) + " "
    return all(f" {w} " in t or f" {w}'s " in t for w in words)


FIRST = """You describe one person from the user's own diary, using ONLY the numbered sources below. Today is 2026-12-08.
The diary's writer is the user: "I", "me" and "my" in a source mean the user, never {name}.
Write ONE short sentence, at most 20 words, that starts with "{name} is".
- Say who {name} is to the user if the sources show it (your friend, your sister, your manager, a client…); if they don't, say what {name} does or did, without guessing a relationship.
- Add the one thing about {name} that matters most to the user, not a list.
- Call the user "you". Never write "a person", "the user" or "the sources".
- Cite it with its source numbers in square brackets, like [1] or [2][3].
- If no source says anything about {name}, reply with the single word NOT_FOUND.

Sources:
{sources}"""
RETRY = """You describe one person from the user's own diary, using ONLY the numbered sources below. Today is 2026-12-08.
The diary's writer is the user: "I", "me" and "my" in a source mean the user, never {name}.
Write ONE short sentence, at most 20 words, that starts with "{name}" and says what {name} did or does in the sources.
- Don't say what {name} is to the user (friend, family, colleague): only what {name} did or does.
- Call the user "you". Never write "a person", "the user" or "the sources".
- Cite it with its source numbers in square brackets, like [1] or [2][3].
- If no source says anything about {name}, reply with the single word NOT_FOUND.

Sources:
{sources}"""


def ask(prompt):
    body = json.dumps({"messages": [{"role": "user", "content": prompt}], "temperature": 0, "max_tokens": 160}).encode()
    r = json.load(urllib.request.urlopen(urllib.request.Request(URL, body, {"Content-Type": "application/json"}), timeout=120))
    return r["choices"][0]["message"]["content"].split("</think>")[-1].strip()


for name in ["Tom", "Dr Okafor", "Daniel", "Gemma", "Priya", "Jonah", "Rosa", "Sam", "Aunt Carol", "Mrs Okoye"]:
    pieces = [n for n in notes if names(n["text"], name)][:6]
    src = "\n".join(f"[{i + 1}] ({n['date'][:10]}, note) \"{n['text'][:600]}\"" for i, n in enumerate(pieces))
    first = ask(FIRST.format(name=name, sources=src)).split("\n")[0]
    retry = ask(RETRY.format(name=name, sources=src)).split("\n")[0]
    print(f"{name} ({len(pieces)} notes)\n  first: {first}\n  retry: {retry}")
