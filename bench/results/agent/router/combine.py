"""Two agents' facts, one reply: (A) each part written alone and joined, (B) one LLM call from both agents' facts.

LFM3 on the Mac (the phone's file, temperature 0). Usage: python3 combine.py > combine.txt
"""
import json
import re
import urllib.request

URL = "http://127.0.0.1:9935/v1/chat/completions"
ABOUT = {
    "Finance": "the user's money: spending, bills, income, invoices, loans, regular payments and savings",
    "Personal": "the user's personal details: ID numbers, passwords and codes, contact details, addresses, expiry dates",
}
RULES = """Rules:
- The first sentence answers exactly what was asked: a "when" question gets the date, a "how much" question the amount, a "which" or "who" question the name.
- At most two sentences.
- Copy every amount, date, number, code, email and name exactly as it is written in what you found.
- Leave out what doesn't answer the question.
- If what you found doesn't answer the question, say you don't have it, and don't guess.
- Speak to the user as "you". No lists, no quotes, no source numbers."""
V1 = "You are Nodel's {agent} agent, on the user's phone. You looked up {about} to answer their question. Write your reply to the user from what you found.\n\n" + RULES
MAIN = """You are Nodel, on the user's phone. The user asked two things, and two of your agents each looked up one: {who}. Write your reply to the user from what they found.

Rules:
- Answer the first question, then the second, each in one sentence that gives its answer first: a "when" question gets the date, a "how much" question the amount, a "which" or "who" question the name.
- Copy every amount, date, number, code, email and name exactly as it is written in what they found.
- Leave out what doesn't answer the questions.
- If what an agent found doesn't answer its question, say you don't have it, and don't guess.
- Speak to the user as "you". No lists, no quotes, no source numbers."""

PAIRS = [  # (id, whole question, [(agent, part, facts)])
    ("t01", "What's Rosa's number, and how much did I pay her?", [
        ("Personal", "What's Rosa's number?", "- Rosa's phone number: 07700 900123.\n- Source: from your note of 28 October 2026."),
        ("Finance", "How much did I pay Rosa?", "- You paid Rosa £150 on 4 November 2026; for: Your half of the holding deposit.")]),
    ("t03", "What will my new address be, and what's my share of the rent there?", [
        ("Personal", "What will my new address be?", "- Your address now: Flat 3, 41 Ditchling Rise, Brighton (on your Harbour Mutual Insurance document).\n- Your address from 9 January: Flat 2, 14 Marlow Terrace, Brighton (your note of 20 November 2026)."),
        ("Finance", "What's my share of the rent there?", "- Your share: £575; noted 27 October 2026.")]),
    ("t04", "How much does Jonah owe me, and what's Mum's number?", [
        ("Finance", "How much does Jonah owe me?", "- You lent Jonah £60 on 9 November 2026; for: his train back to Leeds.\n- Jonah owes you £60, due back by 28 November 2026."),
        ("Personal", "What's Mum's number?", "- Your emergency contact at work: Mum, 07700 900456.\n- Source: from your note of 14 August 2026.")]),
    ("t05", "What email did I give Rosa, and how much is the holding deposit?", [
        ("Personal", "What email did I give Rosa?", "- Your email: maya.example@example.com.\n- Source: from your note of 28 October 2026."),
        ("Finance", "How much is the holding deposit?", "- Amount asked for: £300; for: holding deposit; noted 28 October 2026.")]),
    ("t12", "What's my contents insurance policy number, and how much was my energy bill?", [
        ("Personal", "What's my contents insurance policy number?", "- Your policy number with Harbour Mutual Insurance: HM-55821-C.\n- Source: from your Harbour Mutual Insurance document."),
        ("Finance", "How much was my energy bill?", "- Octopus Energy bill: £84.20, dated 10 November 2026, due 1 December 2026.")]),
    ("e1", "What's my NHS number and which invoice hasn't Halcyon paid?", [
        ("Personal", "What's my NHS number?", "- Your NHS number: 999 123 4567.\n- Source: from your note of 7 April 2026."),
        ("Finance", "Which invoice hasn't Halcyon paid?", "- Halcyon paid you £1,800 on 28 July 2026.\n- Invoice #014 to Halcyon: £1,800, sent 26 June 2026, due 26 July 2026, paid on 28 July 2026; for: the brand guidelines.\n- Invoice #017 to Halcyon: £950, sent 31 October 2026, due 14 November 2026, not paid yet; for: all 24 website icons.\n- Total invoiced to Halcyon: £2,750.")]),
    ("e2", "When does my contents insurance renew, and how much did I put into savings?", [
        ("Personal", "When does my contents insurance renew?", "- Your next renewal with Harbour Mutual Insurance: 3 June 2027.\n- Source: from your Harbour Mutual Insurance document."),
        ("Finance", "How much did I put into savings?", "- Put into savings: £400 on 28 July 2026.")]),
    ("e3", "How much was my gym membership and what's the Wi-Fi password?", [
        ("Finance", "How much was my gym membership?", "- Regular payment: £34 a month, cancelled; for: the gym; noted 19 May 2026."),
        ("Personal", "What's the Wi-Fi password?", "- Your Wi-Fi password: tidal-orchid-58.\n- Source: from your note of 2 May 2026.")]),
    ("e4", "What's the dentist's number, and how much did the thank-you book cost?", [
        ("Personal", "What's the dentist's number?", "- Seafront Dental Practice's phone number: 01632 960 314.\n- Source: from your Seafront Dental Practice document."),
        ("Finance", "How much did the thank-you book cost?", "- Spent £12.99 at Fernhill Books on 19 November 2026; for: a thank-you book.")]),
    ("e5", "What's my donor number, and how much do I put towards the Kemp Town rent each month?", [
        ("Personal", "What's my donor number?", "- Your donor number: DN 5830 214.\n- Source: from your note of 26 September 2026."),
        ("Finance", "How much do I put towards the Kemp Town rent each month?", "- Your share: £575; noted 27 October 2026.")]),
]
VALUE = re.compile(r"[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}|(?<![\w])(?:£?\d[\d,.:/\-‑–]*\d|£?\d|[A-Z]{1,4}[-‑]?\d[\w\-‑]*)(?![\w])")


def values(t):
    return [v.rstrip(".,") for v in VALUE.findall(t)]


def changed(facts, reply):
    given = set(values(facts))
    return [v for v in values(reply) if v not in given]


def chat(system, user):
    body = json.dumps({"messages": [{"role": "system", "content": system}, {"role": "user", "content": user}],
                       "temperature": 0, "max_tokens": 200}).encode()
    r = json.load(urllib.request.urlopen(urllib.request.Request(URL, body, {"Content-Type": "application/json"}), timeout=120))
    return r["choices"][0]["message"]["content"].split("</think>")[-1].strip().replace("**", "")


for pid, q, parts in PAIRS:
    print(f"=== {pid} {q}")
    a = [chat(V1.format(agent=ag, about=ABOUT[ag]), f"Question: {part}\n\nWhat you found:\n{facts}") for ag, part, facts in parts]
    joined = " ".join(a)
    print(f"  A joined: {joined}   [changed: {changed(chr(10).join(p[2] for p in parts), joined)}]")
    who = " and ".join(f"your {ag} agent looked up {ABOUT[ag].split(':')[0]}" for ag, _, _ in parts)
    user = f"Question: {q}\n\n" + "\n\n".join(f"What your {ag} agent found, for \"{part}\":\n{facts}" for ag, part, facts in parts)
    b = chat(MAIN.format(who=who), user)
    print(f"  B one:    {b}   [changed: {changed(chr(10).join(p[2] for p in parts), b)}]")
    print()
