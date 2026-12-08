"""Write the router's labels: for every benchmark message, the agent (or agents) that should answer it.

Usage: python3 make_labels.py <repo>   (writes <repo>/testdata/maya/route_labels.jsonl and two_agent_questions.jsonl)
"""
import glob
import json
import sys

repo = sys.argv[1]
M = f"{repo}/testdata/maya"
SET_AGENT = {"health": "health", "finance": "finance", "personal": "personal"}

# Where the right agent isn't the set's own; also_ok: another agent that holds the answer too.
OVERRIDE = {
    "h19": (["health"], ["notes"]),          # next review: the clinic letter (a health document); the notes say it too
    "p03": (["notes"], ["personal"]),        # where the passport is kept: a note, not a personal detail
    "p10": (["notes"], ["personal"]),        # who has the spare key
    "p12": (["personal"], ["notes"]),        # next check-up: the dental card
    "y12": (["finance"], ["notes"]),         # what was bought: the receipt's items
}
MAYA = {  # Maya's 25: the notes agent unless the answer is a money record or a personal detail.
    "q06": ["personal"], "q07": ["finance"], "q18": ["finance"], "q19": ["finance"], "q20": ["finance"], "q21": ["finance"],
}
MAYA_OK = {"q12": ["finance"], "q11": ["finance"], "q09": ["finance"], "q23": ["finance"], "q14": ["tasks"], "q17": ["health"],
           "q13": ["tasks"], "q16": ["tasks"], "q06": ["notes"], "q21": ["notes"]}

rows = []
for f in sorted(glob.glob(f"{M}/*questions*.jsonl")):
    name = f.split("/")[-1]
    # The two-agent questions are added below; the held-out set is kept apart.
    if name.startswith(("two_agent", "route_")):
        continue
    kind = name.split("_")[0]
    for l in open(f):
        if not l.strip():
            continue
        q = json.loads(l)
        if kind in SET_AGENT:
            agents, ok = OVERRIDE.get(q["id"], ([SET_AGENT[kind]], []))
        else:
            agents, ok = MAYA.get(q["id"], ["notes"]), MAYA_OK.get(q["id"], [])
        rows.append({"id": q["id"], "text": q["question"], "set": name.removesuffix(".jsonl"), "agents": agents, "also_ok": ok})

for l in open(f"{M}/actions.jsonl"):
    if l.strip():
        a = json.loads(l)
        # "Make a note that…" writes a note; "I've paid Priya back" ticks off a to-do, and tells memory too.
        rows.append({"id": a["id"], "text": a["request"], "set": "actions", "agents": ["tasks"],
                     "also_ok": ["notes"] if a["tool"] in ("create_note",) or a["id"] == "a07" else []})

# The router benchmark's messages (RouterBench), by the agent that answers them now.
ROUTER = [
    ("can you make it brighter in here", "phone"), ("wake me at 6:45 tomorrow", "phone"), ("I need some light", "phone"),
    ("call mum", "phone"), ("text Priya that I'm running late", "phone"), ("how do I get to Brighton station", "phone"),
    ("play some jazz", "phone"), ("turn the volume down a bit", "phone"), ("take a selfie", "phone"),
    ("what did Priya say about the flat", "notes"), ("when is my next appointment", "notes"),
    ("who recommended the hotel", "notes"), ("what did I spend at Argos", "finance"), ("did I ever reply to Tom", "notes"),
    ("where did I put the spare key", "notes"), ("what's my sister's name", "notes"), ("what was the name of that ramen place", "notes"),
    ("how many calories have I had today", "fitness"), ("am I on track with my weight", "fitness"), ("how many steps did I do", "fitness"),
    ("log 2 eggs and toast", "fitness"), ("what should I eat to hit my protein goal", "fitness"),
    ("the spare key is under the blue pot", "notes"), ("I lent Jonah 60 pounds", "notes"), ("my passport expires in March", "notes"),
    ("Priya's birthday is on the 3rd of May", "notes"), ("parked on level 3", "notes"),
    ("what's the capital of Peru", "general"), ("tell me a joke", "general"), ("explain photosynthesis briefly", "general"),
    ("write a haiku about rain", "general"), ("how many grams in an ounce", "general"), ("thanks!", "general"),
    ("is it rude to text after 10pm", "general"), ("translate good morning into Spanish", "general"),
    ("who wrote Pride and Prejudice", "general"), ("what's a good name for a cat", "general"),
    ("how long do I boil an egg", "general"), ("what does procrastinate mean", "general"),
]
OK = {"when is my next appointment": ["health", "tasks"], "I lent Jonah 60 pounds": ["finance"], "my passport expires in March": ["personal"]}
for i, (t, a) in enumerate(ROUTER, 1):
    rows.append({"id": f"r{i:02d}", "text": t, "set": "router", "agents": [a], "also_ok": OK.get(t, [])})

# Questions that need two agents, written before any router code. Key points: one or more from each agent's part.
TWO = [
    ("t01", "What's Rosa's number, and how much did I pay her?", ["personal", "finance"], ["07700 900123|07700900123", "£150"]),
    ("t02", "I'm filling in a form at the surgery: what's my NHS number and what medicines am I on?", ["personal", "health"],
     ["999 123 4567|9991234567", "levetiracetam"]),
    ("t03", "What will my new address be, and what's my share of the rent there?", ["personal", "finance"], ["14 marlow terrace", "£575"]),
    ("t04", "How much does Jonah owe me, and what's Mum's number?", ["finance", "personal"], ["£60", "07700 900456|07700900456"]),
    ("t05", "What email did I give Rosa, and how much is the holding deposit?", ["personal", "finance"], ["maya.example@example.com", "£300"]),
    ("t06", "Am I allergic to anything, and what medicines am I on?", ["personal", "health"], ["penicillin", "levetiracetam"]),
    ("t07", "What blood group am I, and was anything out of range in my November bloods?", ["personal", "health"],
     ["o negative|o-negative|o neg", "tsh"]),
    ("t08", "Who is Daniel, and what's his sister's number?", ["notes", "personal"], ["sound engineer", "07700 900123|07700900123"]),
    ("t09", "Who is Gemma, and which invoice hasn't Halcyon paid?", ["notes", "finance"], ["halcyon", "017"]),
    ("t10", "What did Priya lend me, and have I paid her back for the concert?", ["notes", "finance"], ["overstory", "40"]),
    ("t11", "When's my next check-up at the dentist, and when is my levetiracetam repeat due?", ["personal", "health"],
     ["19 january", "18 dec|18 december|18/12"]),
    ("t12", "What's my contents insurance policy number, and how much was my energy bill?", ["personal", "finance"],
     ["hm-55821-c", "84.20|84.2"]),
    ("t13", "Who is Dr Okafor, and when is my levetiracetam repeat due?", ["notes", "health"], ["neurologist", "18 dec|18 december|18/12"]),
    ("t14", "Why did I turn down the Kemp Town flat at first, and what's my share of the rent now?", ["notes", "finance"], ["£1,150", "£575"]),
    ("t15", "What's the Wi-Fi password, and who has the spare key?", ["personal", "notes"], ["tidal-orchid-58", "okoye"]),
]
with open(f"{M}/two_agent_questions.jsonl", "w") as out:
    for i, q, agents, kp in TWO:
        out.write(json.dumps({"id": i, "question": q, "answerable": True, "key_points": kp, "type": "+".join(agents), "agents": agents}) + "\n")
        rows.append({"id": i, "text": q, "set": "two_agent_questions", "agents": agents, "also_ok": []})

with open(f"{M}/route_labels.jsonl", "w") as out:
    for r in rows:
        out.write(json.dumps(r) + "\n")
from collections import Counter
print(len(rows), "labelled;", Counter(tuple(r["agents"]) for r in rows).most_common())
