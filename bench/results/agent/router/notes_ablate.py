"""Ask's notes answers, one change at a time: which part of the prompt makes LFM3 swap who did what or add facts.

Replays the prompts the phone gave LFM3 (notes-prompts.jsonl, from `--es spike notes`) on the Mac with the phone's LFM3
file, temperature 0. Variants: A as on the phone; B the top 4 sources only; C every source in the second person
("I texted" → "you texted"); D one or two sentences, only what was asked; E = B + C.
Usage: python3 notes_ablate.py notes-prompts.jsonl > notes-ablate.txt
"""
import json
import re
import sys
import urllib.request

URL = "http://127.0.0.1:9935/v1/chat/completions"
rows = [json.loads(l) for l in open(sys.argv[1]) if l.strip()]
YOU = [("I'm", "you're"), ("I am", "you are"), ("I was", "you were"), ("I've", "you've"), ("I'll", "you'll"), ("I'd", "you'd"),
       ("myself", "yourself"), ("mine", "yours"), ("my", "your"), ("me", "you"), ("I", "you")]


def to_you(text):
    for mine, yours in YOU:
        flags = 0 if mine.startswith("I") else re.I
        def sub(m, yours=yours):
            start = text[:0]
            return yours
        text = re.sub(r"(?<![\w'])" + re.escape(mine) + r"(?![\w'])", yours, text, flags=flags)
    # A sentence that began with "I"/"My" begins with a capital.
    return re.sub(r'(^|[.!?]\s+|")(you|your)\b', lambda m: m.group(1) + m.group(2).capitalize(), text)


def split(prompt):
    head, rest = prompt.split("Sources:\n", 1)
    sources, question = rest.rsplit("\n\nQuestion: ", 1)
    lines = [l for l in sources.split("\n") if l.strip()]
    return head, lines, question


def build(head, lines, question):
    return head + "Sources:\n" + "\n".join(lines) + "\n\nQuestion: " + question


def variant(prompt, v):
    head, lines, question = split(prompt)
    if v in ("B", "E"):
        lines = lines[:4]
    if v in ("C", "E"):
        lines = [re.sub(r'"(.*)"$', lambda m: '"' + to_you(m.group(1)) + '"', l) for l in lines]
    if v == "D":
        head = head.replace("- Answer in 1 to 3 short sentences, addressed to the user as \"you\". Give only what answers the question: no other facts, no notes about the sources.",
                            "- Answer in 1 or 2 short sentences, addressed to the user as \"you\": only what the question asks, nothing else from the sources.")
    return build(head, lines, question)


def ask(prompt):
    body = json.dumps({"messages": [{"role": "user", "content": prompt}], "temperature": 0, "max_tokens": 300}).encode()
    r = json.load(urllib.request.urlopen(urllib.request.Request(URL, body, {"Content-Type": "application/json"}), timeout=180))
    return r["choices"][0]["message"]["content"].split("</think>")[-1].strip().replace("\n", " ")


for r in rows:
    print(f"=== {r['question']}")
    print(f"  phone: {r['answer'][:260].replace(chr(10), ' ')}")
    for v in "ABCDE":
        print(f"  {v}: {ask(variant(r['prompt'], v))[:260]}")
    print()
