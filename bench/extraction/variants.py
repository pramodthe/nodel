"""Ways to ask LFM3 for one message's extraction. Each takes the library's system prompt and the message, and returns
the request body for llama-server's /v1/chat/completions."""
from pathlib import Path

TRACE = Path(__file__).parent / "trace"
SYSTEM = (TRACE / "brain2_nano_trace.jsonl.system.txt").read_text()
INSTRUCTIONS = (TRACE / "brain2_nano_trace.jsonl.instructions.txt").read_text()
GRAMMAR = (TRACE / "brain2_nano_trace.jsonl.gbnf").read_text()


def body(user: str, grammar: str = GRAMMAR, system: str = SYSTEM, max_tokens: int = 1500) -> dict:
    return {"messages": [{"role": "system", "content": system}, {"role": "user", "content": user}],
            "temperature": 0, "max_tokens": max_tokens, "grammar": grammar}


def baseline(system: str, text: str) -> dict:
    """What Nodel does today: the library's prompt, the message, the schema's instructions, the schema's grammar."""
    return body(f"{system}\n\n## The message\n{text}\n\n{INSTRUCTIONS}")


# ---------------------------------------------------------------- facts_v1: the ontology in the grammar
import json as _json
import re as _re

TYPES = ["PERSON", "ORGANIZATION", "LOCATION", "EVENT", "OBJECT"]


def parse_library_prompt(system: str) -> dict:
    """The parts of the library's extraction prompt that change per message."""
    intro = system.split("## Entities", 1)[0].strip()
    rels = []
    for m in _re.finditer(r"^  - ([A-Z_]+): ([A-Z |]+?) -> ([A-Z |]+?)\. (.+)$", system, _re.M):
        rels.append((m.group(1), [t.strip() for t in m.group(2).split("|")], [t.strip() for t in m.group(3).split("|")], m.group(4).strip()))
    def section(title):
        m = _re.search(r"^## " + _re.escape(title) + r"[^\n]*\n(.*?)(?=\n\n|\n## |\Z)", system, _re.M | _re.S)
        return m.group(1).strip() if m else ""
    earlier = section("Earlier messages")
    known = [l[2:] for l in section("Entities already in memory").splitlines() if l.startswith("- ")]
    candidates = [l[2:] for l in section("Entities from memory that this message might mean").splitlines() if l.startswith("- ")]
    facts = [l[2:] for l in section("Current facts about these entities").splitlines() if l.startswith("- ")]
    prefs = [l[2:] for l in section("The user's current preferences").splitlines() if l.startswith("- ")]
    return {"intro": intro, "relations": rels, "earlier": earlier, "known": known, "candidates": candidates,
            "facts": facts, "prefs": prefs, "assistant": "written by the assistant" in intro}


def segments(text: str) -> list[str]:
    """Exact pieces of the message a quote may be: each sentence, and each clause of it."""
    out = []
    for s in _re.split(r"(?<=[.!?;])\s+|\n+", text.strip()):
        s = s.strip()
        if not s:
            continue
        out.append(s)
        for c in _re.split(r",\s+|\s+(?:and|but|so|because|which|who)\s+", s):
            c = c.strip(" .,!?;")
            if len(c) >= 4 and c != s:
                out.append(c)
    seen, uniq = set(), []
    for s in out:
        if s not in seen:
            seen.add(s); uniq.append(s)
    return uniq


def lit(s: str) -> str:
    """A GBNF literal that matches the JSON string for s, quotes included."""
    j = _json.dumps(s, ensure_ascii=False)
    return '"' + j.replace("\\", "\\\\").replace('"', '\\"') + '"'


def split_fact(line: str, kinds: set) -> tuple | None:
    words = line.split(" ")
    for i, w in enumerate(words):
        if w in kinds and 0 < i < len(words) - 1:
            return " ".join(words[:i]), w, " ".join(words[i + 1:])
    return None


def facts_grammar(p: dict, text: str) -> str:
    rels = p["relations"]
    by_source = {t: [(name, tgt) for name, src, tgt, _ in rels if t in src] for t in TYPES}
    rules = ['root ::= "{" ws "\\"facts\\":" ws facts "," ws "\\"aliases\\":" ws aliases "," ws "\\"ended\\":" ws ended "," ws "\\"preferences\\":" ws prefs ws "}"']
    rules.append('facts ::= "[" ws ( fact ( "," ws fact )* )? ws "]"')
    rules.append('fact ::= "{" ws "\\"source\\":" ws str "," ws "\\"source_type\\":" ws typed "," ws "\\"target\\":" ws str "," ws "\\"evidence\\":" ws evidence ws "}"')
    alts = []
    for t in TYPES:
        opts = []
        for name, tgts in by_source[t]:
            tt = " | ".join(lit(x) for x in tgts)
            opts.append(f'{lit(name)} "," ws "\\"target_type\\":" ws ( {tt} )')
        if opts:
            alts.append(f'{lit(t)} "," ws "\\"type\\":" ws ( ' + " | ".join(opts) + " )")
    rules.append("typed ::= " + " | ".join(f"( {a} )" for a in alts))
    rules.append('aliases ::= "[" ws ( alias ( "," ws alias )* )? ws "]"')
    rules.append('alias ::= "{" ws "\\"name\\":" ws str "," ws "\\"word\\":" ws str ws "}"')
    segs = segments(text)
    rules.append("evidence ::= " + " | ".join(lit(s) for s in segs))
    kinds = {r[0] for r in rels}
    listed = [f for f in (split_fact(l, kinds) for l in p["facts"]) if f]
    if listed and not p["assistant"]:
        rules.append('ended ::= "[" ws ( endedfact ( "," ws endedfact )* )? ws "]"')
        opts = [f'"{{" ws "\\"source\\":" ws {lit(s)} "," ws "\\"type\\":" ws {lit(k)} "," ws "\\"target\\":" ws {lit(o)}' for s, k, o in listed]
        rules.append('endedfact ::= ( ' + " | ".join(opts) + ' ) "," ws "\\"correction\\":" ws bool "," ws "\\"evidence\\":" ws evidence ws "}"')
    else:
        rules.append('ended ::= "[" ws "]"')
    cats = ["food", "drink", "diet_health", "accommodation", "transport", "activities", "schedule", "budget", "communication", "other"]
    if p["assistant"]:
        rules.append('prefs ::= "[" ws "]"')
    else:
        rules.append('prefs ::= "[" ws ( pref ( "," ws pref )* )? ws "]"')
        current = [_re.sub(r"^\[[a-z_]+\]\s*", "", x) for x in p["prefs"]]
        replaces = " | ".join(["\"null\""] + [lit(c) for c in current])
        rules.append('pref ::= "{" ws "\\"category\\":" ws ( ' + " | ".join(lit(c) for c in cats) + ' ) "," ws "\\"preference\\":" ws str "," ws "\\"replaces\\":" ws ( ' + replaces + ' ) "," ws "\\"evidence\\":" ws evidence ws "}"')
    rules.append('bool ::= "true" | "false"')
    rules.append('str ::= "\\"" ( [^"\\\\\\x7F\\x00-\\x1F] | "\\\\" ["\\\\/bfnrt] )* "\\""')
    rules.append('ws ::= " "?')
    return "\n".join(rules)


EXAMPLES = """Examples (other people's messages):

Message: My cousin Maria lives in Porto and works at Bluefin Press.
{"facts": [{"source": "Maria", "source_type": "PERSON", "type": "KNOWS", "target_type": "PERSON", "target": "user", "evidence": "My cousin Maria lives in Porto"}, {"source": "Maria", "source_type": "PERSON", "type": "RESIDES_AT", "target_type": "LOCATION", "target": "Porto", "evidence": "My cousin Maria lives in Porto"}, {"source": "Maria", "source_type": "PERSON", "type": "EMPLOYED_BY", "target_type": "ORGANIZATION", "target": "Bluefin Press", "evidence": "works at Bluefin Press"}], "aliases": [{"name": "Maria", "word": "cousin"}], "ended": [], "preferences": []}

Message: I moved to Leeds last month. I can't stand cold showers.
(current fact listed: user RESIDES_AT York)
{"facts": [{"source": "user", "source_type": "PERSON", "type": "RESIDES_AT", "target_type": "LOCATION", "target": "Leeds", "evidence": "I moved to Leeds last month."}], "aliases": [], "ended": [{"source": "user", "type": "RESIDES_AT", "target": "York", "correction": false, "evidence": "I moved to Leeds last month."}], "preferences": [{"category": "other", "preference": "dislikes cold showers", "replaces": null, "evidence": "I can't stand cold showers."}]}

Message: Thanks, that helps!
{"facts": [], "aliases": [], "ended": [], "preferences": []}"""


def facts_prompt(p: dict, text: str) -> str:
    lines = [p["intro"], "",
             "Write down, as JSON, what THE MESSAGE at the end states. Only the message: the lists before it are for names and for ended facts, not to extract from.",
             "",
             '- facts: each fact as source -> type -> target. "I", "me", "my" mean the user: name "user", a PERSON. "My sister Ana" is Ana: give the fact Ana SIBLING_OF user, and put "sister" in aliases.',
             "- Types of things: PERSON, ORGANIZATION (company, school, clinic, shop), LOCATION (city, country, hotel, museum, station), EVENT (trip, meeting, appointment), OBJECT (food, drug, product).",
             "- Fact types:"]
    for name, src, tgt, desc in p["relations"]:
        lines.append(f"  {name} ({' | '.join(src)} -> {' | '.join(tgt)}): {desc}")
    lines += ["- ended: a current fact listed below that the message says is no longer true (correction false) or never was (correction true).",
              "- preferences: the user's own likes, dislikes, needs and habits, as a short statement; replaces: the current preference it changes, else null.",
              "- evidence: the part of the message that states it.",
              "- Nothing stated: empty lists.", "", EXAMPLES, ""]
    if p["earlier"]:
        lines += ["## Earlier messages (only to understand the new one)", p["earlier"], ""]
    names = p["known"] + p["candidates"]
    if names:
        lines += ["## Names already in memory (use these exact names)"] + [f"- {n}" for n in names] + [""]
    if p["facts"]:
        lines += ["## Current facts"] + [f"- {f}" for f in p["facts"]] + [""]
    if p["prefs"]:
        lines += ["## The user's current preferences"] + [f"- {f}" for f in p["prefs"]] + [""]
    lines += ["## The message", text]
    return "\n".join(lines)


def to_library(out: str) -> str:
    """The model's facts answer, as the library's extraction JSON."""
    try:
        d = _json.loads(out)
    except Exception:
        return out
    ents, rels = {}, []
    for f in d.get("facts", []):
        for k in ("source", "target"):
            n = f[k]; t = f[f"{k}_type"]
            if n.lower() != "user":
                ents.setdefault(n.lower(), {"name": n, "type": t, "aliases": []})
        rels.append({"source": f["source"], "type": f["type"], "target": f["target"], "confidence": 1.0, "evidence": f["evidence"]})
    for a in d.get("aliases", []):
        e = ents.get(a["name"].lower())
        if e and a["word"] and a["word"].lower() != e["name"].lower():
            e["aliases"].append(a["word"])
    prefs = [{**p, "context": None, "confidence": 1.0, "replaces": p.get("replaces")} for p in d.get("preferences", [])]
    return _json.dumps({"entities": list(ents.values()), "relations": rels, "ended": d.get("ended", []), "preferences": prefs})


def facts_v1(system: str, text: str) -> dict:
    p = parse_library_prompt(system)
    b = body(facts_prompt(p, text), grammar=facts_grammar(p, text))
    b["_post"] = to_library
    return b


# ---------------------------------------------------------------- facts_v2: names from the message, evidence first
SKIP_TYPES = {"ALIAS_OF", "RELATED_TO"}
STOP = {"i", "me", "my", "we", "our", "us", "you", "your", "he", "she", "it", "they", "them", "his", "her", "their", "the", "a", "an",
        "is", "are", "was", "were", "be", "to", "of", "in", "at", "on", "and", "or", "but", "so", "for", "with", "by", "from", "now",
        "today", "yesterday", "tomorrow", "this", "that", "not", "never", "no", "yes", "too", "also", "just", "very", "really"}


def names_from(text: str, known: list[str], max_words: int = 5) -> list[str]:
    """Every name a fact may use: user, a name memory knows, or a run of up to [max_words] words of the message."""
    words = _re.findall(r"[\w$£€][\w'’.$£€-]*", text)
    words = [w.rstrip(".") for w in words]
    out = ["user"] + [_re.sub(r"\s*\([A-Z]+\)$", "", k) for k in known]
    for i in range(len(words)):
        for n in range(1, max_words + 1):
            span = words[i:i + n]
            if len(span) < n:
                break
            if span[0].lower() in STOP or span[-1].lower() in STOP:
                continue
            out.append(" ".join(span))
    seen, uniq = set(), []
    for s in out:
        if s and s.lower() not in seen:
            seen.add(s.lower()); uniq.append(s)
    return uniq


def facts_grammar_v2(p: dict, text: str) -> str:
    rels = [r for r in p["relations"] if r[0] not in SKIP_TYPES]
    by_source = {t: [(name, tgt) for name, src, tgt, _ in rels if t in src] for t in TYPES}
    names = names_from(text, p["known"] + p["candidates"])
    rules = ['root ::= "{" ws "\\"facts\\":" ws facts "," ws "\\"aliases\\":" ws aliases "," ws "\\"ended\\":" ws ended "," ws "\\"preferences\\":" ws prefs ws "}"']
    rules.append('facts ::= "[" ws ( fact ( "," ws fact )* )? ws "]"')
    rules.append('fact ::= "{" ws "\\"evidence\\":" ws evidence "," ws "\\"source\\":" ws name "," ws "\\"source_type\\":" ws typed "," ws "\\"target\\":" ws name ws "}"')
    alts = []
    for t in TYPES:
        opts = [f'{lit(name)} "," ws "\\"target_type\\":" ws ( {" | ".join(lit(x) for x in tgts)} )' for name, tgts in by_source[t]]
        if opts:
            alts.append(f'{lit(t)} "," ws "\\"type\\":" ws ( ' + " | ".join(opts) + " )")
    rules.append("typed ::= " + " | ".join(f"( {a} )" for a in alts))
    rules.append("name ::= " + " | ".join(lit(n) for n in names))
    rules.append('aliases ::= "[" ws ( alias ( "," ws alias )* )? ws "]"')
    rules.append('alias ::= "{" ws "\\"name\\":" ws name "," ws "\\"word\\":" ws name ws "}"')
    rules.append("evidence ::= " + " | ".join(lit(s) for s in segments(text)))
    kinds = {r[0] for r in p["relations"]}
    listed = [f for f in (split_fact(l, kinds) for l in p["facts"]) if f]
    if listed and not p["assistant"]:
        rules.append('ended ::= "[" ws ( endedfact ( "," ws endedfact )* )? ws "]"')
        opts = [f'"{{" ws "\\"evidence\\":" ws evidence "," ws "\\"source\\":" ws {lit(s)} "," ws "\\"type\\":" ws {lit(k)} "," ws "\\"target\\":" ws {lit(o)}' for s, k, o in listed]
        rules.append('endedfact ::= ( ' + " | ".join(opts) + ' ) "," ws "\\"correction\\":" ws bool ws "}"')
    else:
        rules.append('ended ::= "[" ws "]"')
    cats = ["food", "drink", "diet_health", "accommodation", "transport", "activities", "schedule", "budget", "communication", "other"]
    if p["assistant"]:
        rules.append('prefs ::= "[" ws "]"')
    else:
        rules.append('prefs ::= "[" ws ( pref ( "," ws pref )* )? ws "]"')
        current = [_re.sub(r"^\[[a-z_]+\]\s*", "", x) for x in p["prefs"]]
        replaces = " | ".join(["\"null\""] + [lit(c) for c in current])
        rules.append('pref ::= "{" ws "\\"evidence\\":" ws evidence "," ws "\\"category\\":" ws ( ' + " | ".join(lit(c) for c in cats) + ' ) "," ws "\\"preference\\":" ws short "," ws "\\"replaces\\":" ws ( ' + replaces + ' ) ws "}"')
    rules.append('short ::= "\\"" [^"\\\\\\x7F\\x00-\\x1F?:()]{2,60} "\\""')
    rules.append('bool ::= "true" | "false"')
    rules.append('ws ::= " "?')
    return "\n".join(rules)


EXAMPLES_V2 = """Three examples, about other people (never copy them):

Message: My cousin Maria lives in Porto and works at Bluefin Press.
{"facts": [{"evidence": "My cousin Maria lives in Porto", "source": "Maria", "source_type": "PERSON", "type": "KNOWS", "target_type": "PERSON", "target": "user"}, {"evidence": "My cousin Maria lives in Porto", "source": "Maria", "source_type": "PERSON", "type": "RESIDES_AT", "target_type": "LOCATION", "target": "Porto"}, {"evidence": "works at Bluefin Press", "source": "Maria", "source_type": "PERSON", "type": "EMPLOYED_BY", "target_type": "ORGANIZATION", "target": "Bluefin Press"}], "aliases": [{"name": "Maria", "word": "cousin"}], "ended": [], "preferences": []}

Message: I moved to Leeds last month.
(current facts: user RESIDES_AT York)
{"facts": [{"evidence": "I moved to Leeds last month.", "source": "user", "source_type": "PERSON", "type": "RESIDES_AT", "target_type": "LOCATION", "target": "Leeds"}], "aliases": [], "ended": [{"evidence": "I moved to Leeds last month.", "source": "user", "type": "RESIDES_AT", "target": "York", "correction": false}], "preferences": []}

Message: Thanks, that helps!
{"facts": [], "aliases": [], "ended": [], "preferences": []}"""


def facts_prompt_v2(p: dict, text: str) -> str:
    lines = [p["intro"], "",
             "Write down, as JSON, the facts THE MESSAGE at the end states. Only that message: what comes before it is there to know names and current facts.",
             "",
             '- facts: each one as source, type, target, with the part of the message that states it (evidence). "I", "me", "my" mean the user: name "user".',
             '- "My sister Ana": the fact is Ana SIBLING_OF user, and "sister" goes in aliases. Only state what the message says; nothing it says is false.',
             "- Kinds: PERSON, ORGANIZATION (company, school, clinic, shop), LOCATION (city, country, hotel, museum, station), EVENT (trip, meeting, appointment), OBJECT (food, drug, product).",
             "- Fact types:"]
    for name, src, tgt, desc in p["relations"]:
        if name not in SKIP_TYPES:
            lines.append(f"  {name} ({' | '.join(src)} -> {' | '.join(tgt)}): {desc}")
    lines += ["- ended: a current fact listed below that the message says is no longer true (correction false) or never was (correction true).",
              "- preferences: the user's own likes, dislikes, needs and habits, as a short statement; replaces: the current preference it changes, else null.",
              "- Nothing stated: empty lists.", "", EXAMPLES_V2, ""]
    if p["earlier"]:
        lines += ["## Earlier messages (only to understand the new one)", p["earlier"], ""]
    names = p["known"] + p["candidates"]
    if names:
        lines += ["## Names already in memory (use these exact names)"] + [f"- {n}" for n in names] + [""]
    if p["facts"]:
        lines += ["## Current facts"] + [f"- {f}" for f in p["facts"]] + [""]
    if p["prefs"]:
        lines += ["## The user's current preferences"] + [f"- {f}" for f in p["prefs"]] + [""]
    lines += ["## The message", text]
    return "\n".join(lines)


def facts_v2(system: str, text: str) -> dict:
    p = parse_library_prompt(system)
    b = body(facts_prompt_v2(p, text), grammar=facts_grammar_v2(p, text))
    b["_post"] = to_library
    return b


# ---------------------------------------------------------------- facts_v3: think briefly, then the constrained answer
THINK_URL = "http://127.0.0.1:9936/v1/chat/completions"


def facts_grammar_v3(p: dict, text: str, think_chars: int = 1200) -> str:
    g = facts_grammar_v2(p, text)
    # v1's field order: the fact first, then the words that state it.
    g = g.replace('fact ::= "{" ws "\\"evidence\\":" ws evidence "," ws "\\"source\\":" ws name "," ws "\\"source_type\\":" ws typed "," ws "\\"target\\":" ws name ws "}"',
                  'fact ::= "{" ws "\\"source\\":" ws name "," ws "\\"source_type\\":" ws typed "," ws "\\"target\\":" ws name "," ws "\\"evidence\\":" ws evidence ws "}"')
    g = g.replace("root ::= ", "answer ::= ", 1)
    return f'root ::= think "</think>" [ \\n]* answer\nthink ::= [^<]{{0,{think_chars}}}\n' + g


def facts_v3(system: str, text: str) -> dict:
    p = parse_library_prompt(system)
    prompt = facts_prompt(p, text).replace(
        "Write down, as JSON, what THE MESSAGE at the end states.",
        "Think briefly (a few lines) about what THE MESSAGE at the end states, then write it down as JSON.")
    b = body(prompt, grammar=facts_grammar_v3(p, text), max_tokens=1200)
    b["_post"] = to_library
    b["_url"] = THINK_URL
    return b


# ---------------------------------------------------------------- decide_v1: LFM3 names things, d1 decides the facts
import urllib.request as _url

LFM_URL = "http://127.0.0.1:9935/v1/chat/completions"
D1_URL = "http://127.0.0.1:9932/v1/systemone"
FIRST_PERSON = _re.compile(r"\b(i|i'm|i’m|i've|i'd|i'll|me|my|mine|we|our|us|ours)\b", _re.I)
SYMMETRIC = {"KNOWS", "SIBLING_OF", "PARTNER_OF", "NEAR", "PARTNER_WITH"}
SAY = {
    "KNOWS": "{a} and {b} know each other (friends, colleagues or acquaintances)",
    "SIBLING_OF": "{a} is a brother or sister of {b}",
    "PARENT_OF": "{a} is a mother or father of {b}",
    "PARTNER_OF": "{a} is the spouse or romantic partner of {b}",
    "EMPLOYED_BY": "{a} works for {b}",
    "MEMBER_OF": "{a} belongs to {b} as a member, pupil or student",
    "SUBSIDIARY_OF": "{a} is owned or controlled by {b}",
    "PARTNER_WITH": "the organizations {a} and {b} work together",
    "HEADQUARTERS_AT": "{a} has its main office in {b}",
    "OWNS": "{a} owns {b}",
    "USES": "{a} uses {b}",
    "RESIDES_AT": "{a} lives in {b}",
    "LOCATED_AT": "{a} is located in {b}",
    "LOCATED_IN": "{a} is inside {b}",
    "NEAR": "{a} is near {b}",
    "PARTICIPATED_IN": "{a} took part in {b}",
    "OCCURRED_AT": "{a} took place in {b}",
    "INVOLVED": "{a} involved {b}",
    "VISITED": "{a} has been to {b}",
    "PLANS_TO_VISIT": "{a} plans to visit {b}",
    "BOOKED": "{a} booked or bought {b}",
    "RECOMMENDED": "{a} recommended {b}",
    "LIKES": "{a} likes {b}",
    "DISLIKES": "{a} dislikes {b}",
    "ALLERGIC_TO": "{a} is allergic to {b}",
}


def _post(url, body, timeout=300):
    req = _url.Request(url, _json.dumps(body).encode(), {"Content-Type": "application/json"})
    with _url.urlopen(req, timeout=timeout) as r:
        return _json.load(r)


def things_grammar(p: dict, text: str) -> str:
    names = [n for n in names_from(text, p["known"] + p["candidates"]) if n != "user"]
    cats = ["food", "drink", "diet_health", "accommodation", "transport", "activities", "schedule", "budget", "communication", "other"]
    current = [_re.sub(r"^\[[a-z_]+\]\s*", "", x) for x in p["prefs"]]
    rules = ['root ::= "{" ws "\\"entities\\":" ws ents "," ws "\\"preferences\\":" ws prefs ws "}"',
             'ents ::= "[" ws ( ent ( "," ws ent )* )? ws "]"',
             'ent ::= "{" ws "\\"name\\":" ws name "," ws "\\"type\\":" ws ( ' + " | ".join(lit(t) for t in TYPES) + ' ) "," ws "\\"aliases\\":" ws "[" ws ( name ( "," ws name )* )? ws "]" ws "}"',
             "name ::= " + " | ".join(lit(n) for n in names),
             "evidence ::= " + " | ".join(lit(s) for s in segments(text))]
    if p["assistant"]:
        rules.append('prefs ::= "[" ws "]"')
    else:
        rules.append('prefs ::= "[" ws ( pref ( "," ws pref )* )? ws "]"')
        rules.append('pref ::= "{" ws "\\"category\\":" ws ( ' + " | ".join(lit(c) for c in cats) + ' ) "," ws "\\"preference\\":" ws short "," ws "\\"replaces\\":" ws ( ' + " | ".join(["\"null\""] + [lit(c) for c in current]) + ' ) "," ws "\\"evidence\\":" ws evidence ws "}"')
    rules += ['short ::= "\\"" [^"\\\\\\x7F\\x00-\\x1F?:()]{2,60} "\\""', 'ws ::= " "?']
    return "\n".join(rules)


THINGS_EXAMPLE = """Example (someone else's message):
Message: My cousin Maria lives in Porto and loves jazz. I hate early flights.
{"entities": [{"name": "Maria", "type": "PERSON", "aliases": ["cousin"]}, {"name": "Porto", "type": "LOCATION", "aliases": []}, {"name": "jazz", "type": "OBJECT", "aliases": []}], "preferences": [{"category": "transport", "preference": "dislikes early flights", "replaces": null, "evidence": "I hate early flights."}]}"""


def things_prompt(p: dict, text: str) -> str:
    lines = [p["intro"], "",
             "List what THE MESSAGE at the end names, as JSON. Only that message.",
             "- entities: each person, organization (company, school, clinic, shop), location (city, country, hotel, museum, station), event (trip, meeting, appointment) or object (food, drug, product) it names, once. Not the writer: \"I\", \"me\" and \"my\" are the user, who is always there. \"My sister Ana\" is Ana, with the alias \"sister\".",
             "- preferences: the writer's own likes, dislikes, needs and habits, as a short statement; replaces: the current preference it changes, else null.",
             "", THINGS_EXAMPLE, ""]
    names = p["known"] + p["candidates"]
    if p["earlier"]:
        lines += ["## Earlier messages (only to understand the new one)", p["earlier"], ""]
    if names:
        lines += ["## Names already in memory (if the message means one, use its exact name)"] + [f"- {n}" for n in names] + [""]
    if p["prefs"]:
        lines += ["## The user's current preferences"] + [f"- {f}" for f in p["prefs"]] + [""]
    lines += ["## The message", text]
    return "\n".join(lines)


def mentioned(name: str, aliases: list, text: str) -> bool:
    low = text.lower()
    words = [name] + aliases + [w for w in name.split() if len(w) > 3]
    return any(w and w.lower() in low for w in words)


def sentence_for(text: str, *names) -> str:
    sentences = [s.strip() for s in _re.split(r"(?<=[.!?;])\s+|\n+", text.strip()) if s.strip()]
    for n in names:
        for w in [n] + [x for x in n.split() if len(x) > 3]:
            for s in sentences:
                if w and w.lower() != "user" and w.lower() in s.lower():
                    return s
    return sentences[0] if sentences else text


def ask_d1(state: str, questions: dict, batch: int = 16) -> dict:
    out = {}
    items = list(questions.items())
    for i in range(0, len(items), batch):
        chunk = dict(items[i:i + batch])
        r = _post(D1_URL, {"state": state, "questions": {k: {"type": "noul", "instructions": q} for k, q in chunk.items()}})
        out.update({k: v["noul"] for k, v in r["answers"].items()})
    return out


def say(kind: str, a: str, b: str) -> str:
    who = lambda n: "the writer" if n == "user" else n
    return SAY.get(kind, "{a} " + kind.lower().replace("_", " ") + " {b}").format(a=who(a), b=who(b))


def decide(system: str, text: str, threshold: float = 0.5, batch: int = 16, things_fn=None) -> str:
    p = parse_library_prompt(system)
    if p["assistant"]:
        return _json.dumps({"entities": [], "relations": [], "ended": [], "preferences": []})
    if things_fn is not None:
        things = things_fn(p, text)
    else:
        r = _post(LFM_URL, body(things_prompt(p, text), grammar=things_grammar(p, text), max_tokens=600))
        try:
            things = _json.loads((r["choices"][0]["message"]["content"] or "").split("</think>")[-1])
        except Exception:
            things = {"entities": [], "preferences": []}
    ents = []
    for e in things.get("entities", []):
        if e["name"].lower() != "user" and mentioned(e["name"], e.get("aliases", []), text) and e["name"].lower() not in {x["name"].lower() for x in ents}:
            ents.append(e)
    nodes = ([("user", "PERSON")] if FIRST_PERSON.search(text) else []) + [(e["name"], e["type"]) for e in ents]
    rels = [r_ for r_ in p["relations"] if r_[0] not in SKIP_TYPES]
    candidates, questions = [], {}
    for a, ta in nodes:
        for b, tb in nodes:
            if a == b:
                continue
            for kind, src, tgt, _ in rels:
                if ta not in src or tb not in tgt:
                    continue
                if kind in SYMMETRIC and (a == "user" or (b != "user" and a > b)):
                    continue  # asked once: the user as the target, else in name order
                k = f"q{len(candidates)}"
                candidates.append((a, kind, b))
                questions[k] = f"Does the message say that {say(kind, a, b)}?"
    answers = ask_d1(text, questions, batch) if questions else {}
    relations = []
    for i, (a, kind, b) in enumerate(candidates):
        prob = answers.get(f"q{i}", 0)
        if prob >= threshold:
            relations.append({"source": a, "type": kind, "target": b, "confidence": round(prob, 2), "evidence": sentence_for(text, b, a)})
    kinds = {x[0] for x in p["relations"]}
    listed = [f for f in (split_fact(l, kinds) for l in p["facts"]) if f]
    ended = []
    if listed:
        q = {f"e{i}": f"Does the message say that it is no longer true, or never was true, that {say(k, s, o)}?" for i, (s, k, o) in enumerate(listed)}
        a1 = ask_d1(text, q, batch)
        for i, (s, k, o) in enumerate(listed):
            if a1.get(f"e{i}", 0) >= threshold:
                c = _post(D1_URL, {"state": text, "questions": {"c": {"type": "noul", "instructions": f"Does the message say that it was never true (a mistake being corrected) that {say(k, s, o)}?"}}})
                ended.append({"source": s, "type": k, "target": o, "correction": c["answers"]["c"]["noul"] >= 0.5, "evidence": sentence_for(text, o, s)})
    entities = [{"name": e["name"], "type": e["type"], "aliases": [x for x in e.get("aliases", []) if x.lower() != e["name"].lower()]} for e in ents]
    prefs = [{**x, "context": None, "confidence": 1.0} for x in things.get("preferences", [])]
    return _json.dumps({"entities": entities, "relations": relations, "ended": ended, "preferences": prefs})


def decide_v1(system: str, text: str) -> dict:
    return {"_direct": decide(system, text)}


def decide_single(system: str, text: str) -> dict:
    """decide_v1 with one d1 question per request (questions in one request may sway each other)."""
    return {"_direct": decide(system, text, batch=1)}


# ---------------------------------------------------------------- replay: decide_v1's saved answers, filtered (no phone)
_SAVED = {}
GENERIC_TYPES = ["LIKES", "USES", "RECOMMENDED", "KNOWS", "LOCATED_AT", "VISITED", "PARTICIPATED_IN", "DISLIKES"]  # weakest first
TIME = _re.compile(r"^(?:(?:last|next|this)\s+)?(?:today|tonight|yesterday|tomorrow|now|week|weekend|month|year|night|morning|evening|"
                   r"monday|tuesday|wednesday|thursday|friday|saturday|sunday|january|february|march|april|may|june|july|august|"
                   r"september|october|november|december|\d.*)$", _re.I)
NOT_THINGS = {"love", "like", "hate", "engineer", "hotel", "place", "food", "thing", "trip", "school", "doctor", "clinic", "news",
              "budget", "night", "nights", "lol"}


def _saved(text):
    if not _SAVED:
        for l in open(Path(__file__).parent / "results" / "decide-v1-answers.jsonl"):
            x = _json.loads(l)
            _SAVED[x["message"]] = _json.loads(x["output"])
    return _SAVED[text]


def junk(name: str) -> bool:
    n = name.strip()
    return bool(TIME.match(n)) or any(ch in n for ch in "$£€") or n.lower() in NOT_THINGS


def replay(threshold=0.5, one_per_pair=False, clean_entities=False, known_names=False):
    def variant(system, text):
        o = _json.loads(_json.dumps(_saved(text)))
        p = parse_library_prompt(system)
        names = {e["name"] for e in o["entities"]}
        rename = {}
        if clean_entities:
            for n in list(names):
                longer = [m for m in names if m != n and n.lower() in m.lower()]
                if junk(n) or longer:
                    rename[n] = None if junk(n) or not longer else max(longer, key=len)
        if known_names:
            known = [_re.sub(r"\s*\([A-Z]+\)$", "", k) for k in p["known"] + p["candidates"]]
            for n in names:
                hit = [k for k in known if k.lower() != n.lower() and n.lower() in k.lower()]
                if hit and rename.get(n, n) is not None:
                    rename[n] = max(hit, key=len)
        def fix(n):
            return rename.get(n, n)
        rels = []
        for r in o["relations"]:
            a, b = fix(r["source"]), fix(r["target"])
            if a is None or b is None or a == b or r["confidence"] < threshold:
                continue
            rels.append({**r, "source": a, "target": b})
        if one_per_pair:
            best = {}
            for r in rels:
                key = frozenset((r["source"].lower(), r["target"].lower()))
                rank = (r["confidence"], -GENERIC_TYPES.index(r["type"]) if r["type"] in GENERIC_TYPES else 1)
                if key not in best or rank > best[key][0]:
                    best[key] = (rank, r)
            rels = [v[1] for v in best.values()]
        ents = [e for e in o["entities"] if fix(e["name"]) == e["name"]]
        o["relations"], o["entities"] = rels, ents
        return {"_direct": _json.dumps(o)}
    return variant


r_base = replay()
r_t80 = replay(threshold=0.8)
r_pair = replay(one_per_pair=True)
r_pair_t80 = replay(threshold=0.8, one_per_pair=True)
r_all = replay(threshold=0.8, one_per_pair=True, clean_entities=True, known_names=True)
r_all_t90 = replay(threshold=0.9, one_per_pair=True, clean_entities=True, known_names=True)
r_all_t70 = replay(threshold=0.7, one_per_pair=True, clean_entities=True, known_names=True)


def _no_word_list(v):
    def variant(system, text):
        global NOT_THINGS
        saved, NOT_THINGS = NOT_THINGS, set()
        try:
            return v(system, text)
        finally:
            NOT_THINGS = saved
    return variant


r_general = _no_word_list(replay(threshold=0.8, one_per_pair=True, clean_entities=True, known_names=True))


# ---------------------------------------------------------------- decide_v2: decide_v1 + general filters (no list tuned on the gold set)
def _nodel_generic() -> set:
    """Nodel's own list of words that name no one (NameSpotter.GENERIC), read from the app's source."""
    src = Path(__file__).resolve().parents[2].joinpath("app/src/main/java/app/brain2/core/privacy/NameSpotter.kt").read_text()
    block = src[src.index("private val GENERIC = setOf("):]
    block = block[:block.index("\n    )\n")]
    return set(_re.findall(r'"([^"]+)"', block))


GENERIC = _nodel_generic()


def filtered(o: dict, p: dict, threshold: float = 0.8) -> dict:
    names = {e["name"] for e in o["entities"]}
    known = [_re.sub(r"\s*\([A-Z]+\)$", "", k) for k in p["known"] + p["candidates"]]
    rename = {}
    for n in names:
        if TIME.match(n.strip()) or any(ch in n for ch in "$£€") or (" " not in n.strip() and n.strip().lower() in GENERIC):
            rename[n] = None
            continue
        longer = [m for m in names if m != n and n.lower() in m.lower()]
        hit = [k for k in known if k.lower() != n.lower() and n.lower() in k.lower()]
        if longer or hit:
            rename[n] = max(longer + hit, key=len)
    fix = lambda n: rename.get(n, n)
    best = {}
    for r in o["relations"]:
        a, b = fix(r["source"]), fix(r["target"])
        if a is None or b is None or a == b or r["confidence"] < threshold:
            continue
        r = {**r, "source": a, "target": b}
        key = frozenset((a.lower(), b.lower()))
        rank = (r["confidence"], -GENERIC_TYPES.index(r["type"]) if r["type"] in GENERIC_TYPES else 1)
        if key not in best or rank > best[key][0]:
            best[key] = (rank, r)
    o = dict(o)
    o["relations"] = [v[1] for v in best.values()]
    o["entities"] = [e for e in o["entities"] if fix(e["name"]) == e["name"]]
    return o


def decide_v2(system: str, text: str) -> dict:
    p = parse_library_prompt(system)
    o = filtered(_json.loads(decide(system, text, threshold=0.5)), p)
    if o["preferences"]:
        q = {f"p{i}": f"Is \"{x['preference']}\" one of the writer's own likes, dislikes, needs or habits, as the message says?"
             for i, x in enumerate(o["preferences"])}
        a = ask_d1(text, q)
        o["preferences"] = [x for i, x in enumerate(o["preferences"]) if a.get(f"p{i}", 0) >= 0.5]
    return {"_direct": _json.dumps(o)}


# ---------------------------------------------------------------- specific facts first
VERBS = {"like", "likes", "love", "loves", "hate", "hates", "want", "wants", "need", "needs", "prefer", "prefers", "enjoy",
         "enjoys", "dislike", "dislikes"}
SEASONS = {"summer", "winter", "spring", "autumn", "fall"}


def specific_first(o: dict, p: dict, specific: float = 0.6, weak: float = 0.8) -> dict:
    names = {e["name"] for e in o["entities"]}
    known = [_re.sub(r"\s*\([A-Z]+\)$", "", k) for k in p["known"] + p["candidates"]]
    rename = {}
    for n in names:
        t = n.strip()
        last = t.lower().split()[-1] if t else ""
        if TIME.match(t) or any(ch in n for ch in "$£€") or (" " not in t and (t.lower() in GENERIC or t.lower() in VERBS)) or last in SEASONS:
            rename[n] = None
            continue
        longer = [m for m in names if m != n and n.lower() in m.lower()]
        hit = [k for k in known if k.lower() != n.lower() and n.lower() in k.lower()]
        if longer or hit:
            rename[n] = max(longer + hit, key=len)
    fix = lambda n: rename.get(n, n)
    pairs = {}
    for r in o["relations"]:
        a, b = fix(r["source"]), fix(r["target"])
        if a is None or b is None or a == b:
            continue
        pairs.setdefault(frozenset((a.lower(), b.lower())), []).append({**r, "source": a, "target": b})
    kept = []
    for rs in pairs.values():
        spec = [r for r in rs if r["type"] not in GENERIC_TYPES and r["confidence"] >= specific]
        vague = [r for r in rs if r["type"] in GENERIC_TYPES and r["confidence"] >= weak]
        pick = max(spec, key=lambda r: r["confidence"]) if spec else (max(vague, key=lambda r: r["confidence"]) if vague else None)
        if pick:
            kept.append(pick)
    o = dict(o)
    o["relations"] = kept
    o["entities"] = [e for e in o["entities"] if fix(e["name"]) == e["name"]]
    return o


def r_specific(system, text):
    return {"_direct": _json.dumps(specific_first(_json.loads(_json.dumps(_saved(text))), parse_library_prompt(system)))}


def r_v2_offline(system, text):
    return {"_direct": _json.dumps(filtered(_json.loads(_json.dumps(_saved(text))), parse_library_prompt(system)))}


# ---------------------------------------------------------------- GLiNER2.5 names the things, d1 decides the facts
# GLiNER2.5 (fastino/gliner2.5-base-v1, 194M parameters, Apache 2.0) marks the spans of a message that are people,
# organizations and so on; d1 then answers yes or no to each fact the ontology allows between them, as in decide().
# It runs as a local service (gliner_server.py, port 9960). Preferences aren't its job: LFM3's saved ones are reused.
GLINER_URL = "http://127.0.0.1:9960/entities"
GLINER_LABELS = {
    "PERSON": "A person named in the message, e.g. Ana, Mum, Dr Patel",
    "ORGANIZATION": "A company, employer, school, clinic, shop or club",
    "LOCATION": "A city, country, area, street, hotel, museum, station or venue",
    "EVENT": "A trip, meeting, appointment, party or other event",
    "OBJECT": "A food, drink, drug, product, book, pet or other thing",
}
TITLES = ["dr", "mr", "mrs", "ms", "miss", "prof"]
PRONOUNS = {"i", "me", "my", "mine", "we", "us", "our", "you", "your", "he", "him", "his", "she", "her", "hers", "they",
            "them", "their", "it", "its", "i'm", "user"}


def gliner_things(p: dict, text: str, threshold: float = 0.5) -> dict:
    r = _post(GLINER_URL, {"text": text, "labels": GLINER_LABELS, "threshold": threshold})
    ents = {}
    for e in sorted(r["entities"], key=lambda e: -e["confidence"]):
        name = _re.sub(r"['’]s$", "", e["text"].strip(" .,;:!?\"'"))
        if not name or name.lower() in PRONOUNS or name.lower().rstrip(".") in TITLES:
            continue
        # GLiNER marks "Okafor" in "Dr Okafor": the person is named with the title the message gives them.
        m = _re.search(r"\b((?:" + "|".join(TITLES) + r")\.?\s+)" + _re.escape(name) + r"\b", text, _re.I) if e["label"] == "PERSON" else None
        if m:
            name = m.group(1).replace(".", "").strip() + " " + name
        ents.setdefault(name.lower(), {"name": name, "type": e["label"], "aliases": []})
    try:
        prefs = _saved(text).get("preferences", [])
    except KeyError:
        prefs = []
    return {"entities": list(ents.values()), "preferences": [{k: x[k] for k in ("category", "preference", "replaces", "evidence") if k in x} for x in prefs]}


def _specific_live(things_fn):
    def variant(system, text):
        p = parse_library_prompt(system)
        o = specific_first(_json.loads(decide(system, text, threshold=0.5, things_fn=things_fn)), p)
        if o["preferences"]:
            q = {f"p{i}": f"Is \"{x['preference']}\" one of the writer's own likes, dislikes, needs or habits, as the message says?"
                 for i, x in enumerate(o["preferences"])}
            a = ask_d1(text, q)
            o["preferences"] = [x for i, x in enumerate(o["preferences"]) if a.get(f"p{i}", 0) >= 0.5]
        return {"_direct": _json.dumps(o)}
    return variant


lfm_specific = _specific_live(None)              # today's pipeline (LfmExtraction), live
gliner_specific = _specific_live(gliner_things)  # GLiNER2.5 base for the entities, the rest the same
