"""Replay Ask's answer step for Maya's questions on the Mac's LFM3, with the exact sources the phone found, and score
each prompt variant on the questions' key points (answerable) or a refusal (not in the notes).

Usage: python answer_eval.py <brain2.db> <phone logcat> <questions.jsonl> <idmap.json> <variant>[,<variant>...]
"""
import json, re, sqlite3, sys, time, urllib.request

db, logfile, qfile, mapfile, variants = sys.argv[1:6]
c = sqlite3.connect(db)
idmap = json.load(open(mapfile))
qs = [json.loads(l) for l in open(qfile)]
# The people memory linked for each question: "linked in memory: [Rosa]" comes just before its "Q:" line.
LINKED = {}
_pending = None
for line in open(logfile, errors="ignore"):
    m = re.search(r"Brain2Ask: linked in memory: \[(.*?)\]", line)
    if m: _pending = [x.strip() for x in m.group(1).split(",") if x.strip()]
    q = re.search(r"Brain2Ask: Q: (.+?) \|", line)
    if q:
        if _pending: LINKED[q.group(1).strip()] = _pending
        _pending = None
# The sources of each question, from Ask's log line: "Q: <question> | ... | sources=[1:n85{...}, 2:n103{...}] | ..."
found = {}
for line in open(logfile, errors="ignore"):
    m = re.search(r"Brain2Ask: Q: (.+?) \| .*?sources=\[(.*?)\] \|", line)
    if m:
        found[m.group(1).strip()] = [int(x) for x in re.findall(r"\d+:n(\d+)\{", m.group(2))]

def source_lines(ids):
    out = []
    for n, nid in enumerate(ids, 1):
        row = c.execute("select c.text, n.note_date from Chunk c join Note n on n.id = c.note_id where c.note_id = ? order by c.idx limit 1", (nid,)).fetchone()
        if row:
            out.append(f"[{n}] ({row[1][:10]}, note) \"{row[0].replace(chr(10), ' ')[:600]}\"")
    return out

RULES = {
    "current": """You answer questions about the user's own diary using ONLY the numbered sources below. Today is 2026-12-07.
Rules:
- Use only facts stated in the sources. Never guess or add outside knowledge.
- Cite every claim with its source number in square brackets, like [1] or [2][3].
- "You" in a source means the user.
- Answer in 1 to 3 short sentences, addressed to the user as "you". Give the answer only.
- If the sources do not answer the question, reply exactly: NOT_FOUND""",
    "answer_first": """You answer questions about the user's own diary from the numbered sources below. Today is 2026-12-07.
Rules:
- Use only facts stated in the sources. Never guess or add outside knowledge.
- The answer may need two sources together: one can say who someone is ("his sister is called Rosa"), another what they did or said.
- Cite every claim with its source number in square brackets, like [1] or [2][3].
- "You" in a source means the user.
- Answer in 1 to 3 short sentences, addressed to the user as "you". Give the answer only, with no notes about the sources.
- Only if no source helps answer the question, reply with the single word NOT_FOUND and nothing else.""",
    "careful": """You answer questions about the user's own diary from the numbered sources below. Today is 2026-12-07.
Rules:
- Use only facts stated in the sources. Never guess or add outside knowledge.
- The answer may need two sources together: one can say who someone is ("his sister is called Rosa"), another what they did or said. Connect people, places or things only when a source says how they are connected.
- Cite every claim with its source number in square brackets, like [1] or [2][3].
- "You" in a source means the user.
- Answer in 1 to 3 short sentences, addressed to the user as "you". Give only what answers the question: no other facts, no notes about the sources.
- Only if no source answers the question, reply with the single word NOT_FOUND and nothing else.""",
}
TOP = {"careful8": ("careful", 8)}

HINT = {"careful_linked": ("careful", "Memory links the people in the question to: {linked}. (A link says only that they are connected; the sources say how.)\n\n")}

def prompt(variant, question, lines):
    hint = ""
    if variant in HINT:
        variant, h = HINT[variant]
        if LINKED.get(question): hint = h.format(linked=", ".join(LINKED[question]))
    variant, n = TOP.get(variant, (variant, None))
    if n: lines = lines[:n]
    return RULES[variant] + "\n\n" + hint + "Sources:\n" + "\n".join(lines) + "\n\nQuestion: " + question

def ask(p):
    body = {"messages": [{"role": "system", "content": "You are Nodel's language model. Follow the instructions exactly and answer only with what they ask for."},
                         {"role": "user", "content": p}], "temperature": 0, "max_tokens": 600}
    r = json.load(urllib.request.urlopen(urllib.request.Request("http://127.0.0.1:9935/v1/chat/completions", json.dumps(body).encode(), {"Content-Type": "application/json"})))
    return r["choices"][0]["message"]["content"].split("</think>")[-1].strip()

REFUSE = re.compile(r"not_found|couldn't find|could not find|don't know|no record|not (?:mentioned|stated)|doesn't say|don't have", re.I)
for v in variants.split(","):
    pts = full = refused = cited_ok = 0; t0 = time.time(); rows = []
    for q in qs:
        ids = found.get(q["question"].strip())
        if ids is None:
            rows.append(f"  {q['id']} (no sources logged)"); continue
        lines = source_lines(ids)
        a = ask(prompt(v, q["question"], lines))
        no = "NOT_FOUND" in a or (not re.search(r"\[\d+\]", a))   # Ask's rule: no citation or NOT_FOUND → not found
        if q["answerable"]:
            got = [k for k in q["key_points"] if not no and k.lower() in a.lower().replace("’", "'")]
            pts += len(got) / len(q["key_points"]); full += len(got) == len(q["key_points"])
            cites = {idmap.get(str(ids[int(n) - 1])) for n in re.findall(r"\[(\d+)\]", a) if 0 < int(n) <= len(ids)}
            cited_ok += bool(cites & set(q["expected_notes"])) and not no
            rows.append(f"  {q['id']} {'✓' if len(got) == len(q['key_points']) else '~' if got else '✗'} {a[:170]!r}")
        else:
            refused += no
            rows.append(f"  {q['id']} {'✓' if no else '✗'} (not in notes) {a[:170]!r}")
    n_ans = sum(q["answerable"] for q in qs)
    print(f"{v}: key points {100 * pts / n_ans:.0f}%, all points {full}/{n_ans}, cites evidence {cited_ok}/{n_ans}, refusals {refused}/{len(qs) - n_ans} · {time.time() - t0:.0f} s")
    print("\n".join(rows))
