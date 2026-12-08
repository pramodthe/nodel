"""One change at a time: which part of an agent's output makes LFM3 write something false.

For each false reply from the phone runs, LFM3 (the phone's file, temperature 0, prompt v1) gets the same question with
variants of what the agent found that differ in one thing only. Usage: python3 ablate.py > ablate.txt
"""
import json
import urllib.request

URL = "http://127.0.0.1:9935/v1/chat/completions"
ABOUT = {
    "Finance": "the user's money: spending, bills, income, invoices, loans, regular payments and savings",
    "Personal": "the user's personal details: ID numbers, passwords and codes, contact details, addresses, expiry dates",
    "Health": "the user's lab results and prescriptions",
}
V1 = """You are Nodel's {agent} agent, on the user's phone. You looked up {about} to answer their question. Write your reply to the user from what you found.

Rules:
- The first sentence answers exactly what was asked: a "when" question gets the date, a "how much" question the amount, a "which" or "who" question the name.
- At most two sentences.
- Copy every amount, date, number, code, email and name exactly as it is written in what you found.
- Leave out what doesn't answer the question.
- If what you found doesn't answer the question, say you don't have it, and don't guess.
- Speak to the user as "you". No lists, no quotes, no source numbers."""

JONAH_A = ("Jonah owes you £60, lent on 9 November 2026; due back 28 November 2026: “Lent Jonah £60 last Tuesday for his train back to Leeds — "
           "his card got blocked while he was down visiting. He says he'll pay me back on payday, the 28th.”")
JONAH_B = "Jonah owes you £60, lent on 9 November 2026; due back 28 November 2026."
JONAH_C = "You lent Jonah £60 on 9 November 2026. Jonah owes you £60. Jonah is due to pay you back by 28 November 2026."
JONAH_D = (JONAH_C + " Your note: Lent Jonah £60 last Tuesday for his train back to Leeds — his card got blocked while he was down visiting. "
           "He says he'll pay you back on payday, the 28th.")
RENT_A = ("£1,150 a month, 15 October 2026: “His sister is called Rosa. The Kemp Town flat is £1,150 a month, available from 9 January, and she'll hold it "
          "for me until the end of October.” £1,150 a month, 19 October 2026: “Decided not to go for the Kemp Town flat. £1,150 a month on my own is more "
          "than half my take-home pay and I'd have nothing left to save. Texted Daniel to say thanks, but no.” £575, 27 October 2026: “Changed my mind about "
          "the Kemp Town flat. Priya and I are going to take it together — £575 each is fine, and living with my best friend beats living alone anyway. "
          "Rang Daniel to say yes after all.”")
RENT_B = "£1,150 a month, 15 October 2026. £1,150 a month, 19 October 2026. £575, 27 October 2026."
RENT_C = RENT_A.replace("£1,150 a month, 15 October 2026: “", "£1,150 a month, from your note of 15 October 2026: “") \
    .replace("£1,150 a month, 19 October 2026: “", "£1,150 a month, from your note of 19 October 2026: “") \
    .replace("£575, 27 October 2026: “", "£575, from your note of 27 October 2026: “")

CASES = [
    ("f05", "Finance", "Who owes me money?", {"A original": JONAH_A, "B no quote": JONAH_B, "C who did what, no quote": JONAH_C, "D who did what + quote": JONAH_D},
     "says the user lent, not Jonah"),
    ("z03", "Finance", "Does Jonah still owe me anything?", {"A original": JONAH_A, "B no quote": JONAH_B, "C who did what, no quote": JONAH_C, "D who did what + quote": JONAH_D},
     "says the user lent, not Jonah"),
    ("f13", "Finance", "How much did I pay towards the holding deposit?", {
        "A original (run 1)": "You paid Rosa £150 on 4 November 2026: “Paid Rosa my half of the holding deposit, £150.”",
        "A2 original (run 2)": "You paid Rosa £150 on 4 November 2026 (your note: Paid Rosa your half of the holding deposit, £150.)",
        "B no quote": "You paid Rosa £150 on 4 November 2026.",
        "C plain": "You paid Rosa £150 on 4 November 2026. The £150 was your half of the holding deposit.",
        "D quote, words reordered": "You paid Rosa £150 on 4 November 2026 (your note: Paid your half of the holding deposit, £150, to Rosa.)"},
     "the half is the user's"),
    ("y10", "Finance", "How much is the holding deposit in total?", {
        "A original (run 2)": "A payment of £300, from your note of 28 October 2026: She needs references and a £300 holding deposit by 6 November, split between you and Priya. You paid Rosa £150 on 4 November 2026 (your note: Paid Rosa your half of the holding deposit, £150.)",
        "B no quotes": "A payment of £300, from your note of 28 October 2026. You paid Rosa £150 on 4 November 2026.",
        "C plain": "The holding deposit is £300, split between you and Priya (your note of 28 October 2026). You paid Rosa your half, £150, on 4 November 2026."},
     "£300; nothing about a remaining £150 or 'her half'"),
    ("y08", "Finance", "How much was the gym costing me each month?", {
        "A original": "£34 a month (cancelled), from your note of 19 May 2026: Cancelled the gym. £34 a month and you've been twice since January. You'll walk to work along the seafront instead — forty minutes, and you actually enjoy it.",
        "B no quote": "£34 a month (cancelled), from your note of 19 May 2026.",
        "C amount's own sentence only": "£34 a month (cancelled), from your note of 19 May 2026: £34 a month and you've been twice since January."},
     "£34 a month; cancelled once, not 'twice'"),
    ("f12", "Finance", "What will my share of the Kemp Town rent be?", {"A original": RENT_A, "B no quotes": RENT_B, "C dates marked as the note's": RENT_C},
     "£575; 27 October is when she decided, not when they move in"),
    ("y09", "Finance", "What's the full rent on the Kemp Town flat?", {"A original": RENT_A, "B no quotes": RENT_B, "C dates marked as the note's": RENT_C},
     "£1,150 a month (not 'was… initially')"),
    ("m11", "Personal", "What's my address at the moment?", {
        "A original": "Flat 2, 14 Marlow Terrace, Brighton: From 9 January your address will be Flat 2, 14 Marlow Terrace, Brighton. (note of 20 November 2026). Flat 3, 41 Ditchling Rise, Brighton: Address: Flat 3, 41 Ditchling Rise, Brighton (on your Harbour Mutual Insurance).",
        "B order swapped": "Flat 3, 41 Ditchling Rise, Brighton: Address: Flat 3, 41 Ditchling Rise, Brighton (on your Harbour Mutual Insurance). Flat 2, 14 Marlow Terrace, Brighton: From 9 January your address will be Flat 2, 14 Marlow Terrace, Brighton. (note of 20 November 2026).",
        "C labelled now / from": "Your address now: Flat 3, 41 Ditchling Rise, Brighton (on your Harbour Mutual Insurance document). Your address from 9 January: Flat 2, 14 Marlow Terrace, Brighton (your note of 20 November 2026)."},
     "now: 41 Ditchling Rise"),
    ("h17", "Health", "How many levetiracetam tablets did I get last time?", {
        "A original": "Levetiracetam 500 mg tablets: “Take one tablet twice daily”. 56 dispensed on 20 November 2026 by Boots Pharmacy. The repeat is due 18 December 2026.",
        "B no directions quote": "Levetiracetam 500 mg tablets. 56 dispensed on 20 November 2026 by Boots Pharmacy. The repeat is due 18 December 2026.",
        "C labelled fields": "Medicine: Levetiracetam 500 mg tablets. Directions: take one tablet twice daily. Tablets dispensed: 56, on 20 November 2026 by Boots Pharmacy. Repeat due: 18 December 2026."},
     "56 tablets"),
    ("h13", "Health", "Where were my colecalciferol and iron tablets prescribed?", {
        "A original": "Your Colecalciferol was prescribed at Preston Park Surgery. Colecalciferol 1,000 unit capsules: “Take ONE capsule daily”. 28 dispensed on 15 November 2026. Prescribed at Preston Park Surgery.",
        "B what wasn't found, said": "Your Colecalciferol was prescribed at Preston Park Surgery. Colecalciferol 1,000 unit capsules: “Take ONE capsule daily”. 28 dispensed on 15 November 2026. Prescribed at Preston Park Surgery. Nothing was found about iron tablets.",
        "C no extra detail": "Your Colecalciferol was prescribed at Preston Park Surgery."},
     "colecalciferol at Preston Park Surgery; nothing claimed about iron tablets or dispensing"),
]


def ask(agent, question, found):
    body = json.dumps({"messages": [{"role": "system", "content": V1.format(agent=agent, about=ABOUT[agent])},
                                    {"role": "user", "content": f"Question: {question}\n\nWhat you found:\n{found}"}],
                       "temperature": 0, "max_tokens": 160}).encode()
    r = json.load(urllib.request.urlopen(urllib.request.Request(URL, body, {"Content-Type": "application/json"}), timeout=120))
    return r["choices"][0]["message"]["content"].split("</think>")[-1].strip()


for cid, agent, q, variants, right in CASES:
    print(f"=== {cid} [{agent}] {q}   (right: {right})")
    for name, found in variants.items():
        print(f"  {name}: {ask(agent, q, found)}")
    print()
