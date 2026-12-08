"""d1 as the agents' router, on the labelled messages: which agent (or two) each message goes to.

Usage: python3 d1_route.py <route_labels.jsonl> [variant]
Reports single-agent accuracy, two-agent questions with both agents found, and single messages given a second agent.
"""
import json
import re
import sys
import time
import urllib.request

URL = "http://127.0.0.1:9932/v1/systemone"
rows = [json.loads(l) for l in open(sys.argv[1]) if l.strip()]

AGENTS = {
    "health": "Health agent: the user's own lab results (blood tests such as TSH, vitamin D, ferritin, cholesterol), their medicines "
              "and prescriptions, pharmacies, repeat prescriptions, clinic letters.",
    "finance": "Finance agent: the user's money: what they spent or bought and what it cost, bills, income and invoices, who owes whom, "
               "lending and paying back, rent, deposits, subscriptions, savings, warranties.",
    "personal": "Personal agent: the user's personal details: ID numbers (NHS number, policy numbers), passport and other expiry dates, "
                "passwords, Wi-Fi, lock codes, phone numbers and emails of people and companies, addresses, blood group, allergies, "
                "emergency contact.",
    "notes": "Notes agent: the rest of the user's own life from their notes: people they know and who they are, what happened, what "
             "they decided and why, plans, promises, where they put things; and anything the user tells Nodel to remember.",
    "tasks": "Tasks agent: the user asks Nodel to add a reminder or a to-do, or asks what is on their to-do list.",
    "phone": "Phone agent: the user wants the phone to do something now: alarm, timer, flashlight, brightness, call, text, maps and "
             "directions, music, volume, camera, settings.",
    "fitness": "Fitness agent: food the user ate or wants to log, calories, diet, weight, steps, exercise.",
    "general": "General agent: anything not about the user's own life: facts about the world, explanations, writing, translation, "
               "maths, jokes, chit-chat.",
}
QUESTION = "Which agent should answer this message?"


def post(state, questions):
    body = json.dumps({"state": state, "questions": questions}).encode()
    r = json.load(urllib.request.urlopen(urllib.request.Request(URL, body, {"Content-Type": "application/json"}), timeout=120))
    return r["answers"]


def choose(text):
    a = post(f"Message: {text}", {"c": {"type": "choice", "instructions": QUESTION, "criteria": AGENTS}})
    return a["c"]["probabilities"]


GRAPH = ["health", "finance", "personal", "notes"]


def needs(text):
    qs = {k: {"type": "noul", "instructions": f"Does a full answer to this message need the {AGENTS[k].split(':')[0]}? "
                                              f"It handles{AGENTS[k].split(':', 1)[1]}"} for k in GRAPH}
    return {k: v["noul"] for k, v in post(f"Message: {text}", qs).items()}


out = []
t0 = time.time()
for r in rows:
    p = choose(r["text"])
    y = needs(r["text"]) if "yesno" in sys.argv[2:] else {}
    out.append({**r, "p": p, "y": y})
print(f"{len(rows)} messages in {time.time() - t0:.0f} s", file=sys.stderr)
json.dump(out, open(sys.argv[1].split("/")[-1].replace(".jsonl", "") + "_d1.json", "w"), indent=0)
