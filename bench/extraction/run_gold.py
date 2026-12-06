"""Run relate-memory's extraction gold set with LFM3 on the phone as the extractor, and score it.

The phone runs llama-server with LFM3-1.7B (adb-forwarded to 127.0.0.1:9935). Each variant turns the library's
extraction request (system prompt + message) into what the model gets, as Nodel's Brain2ChatModel does.

Usage: python run_gold.py <learn_neo4j dir> <variant>[,<variant>...] [--only name,name] [--trace out.jsonl]
"""
import json
import sys
import time
import urllib.request
from pathlib import Path
from types import SimpleNamespace

HERE = Path(__file__).parent
TRACE = HERE / "trace"
URL = "http://127.0.0.1:9935/v1/chat/completions"
SYSTEM = (TRACE / "brain2_nano_trace.jsonl.system.txt").read_text()
INSTRUCTIONS = (TRACE / "brain2_nano_trace.jsonl.instructions.txt").read_text()
GRAMMAR = (TRACE / "brain2_nano_trace.jsonl.gbnf").read_text()

sys.path.insert(0, sys.argv[1])
sys.path.insert(0, str(HERE))
from evals.extractors import GOLD, HashEmbedder, Outcome, score  # noqa: E402
import variants  # noqa: E402


def post(body: dict) -> tuple[str, dict]:
    url = body.pop("_url", URL)
    req = urllib.request.Request(url, json.dumps(body).encode(), {"Content-Type": "application/json"})
    with urllib.request.urlopen(req, timeout=300) as r:
        reply = json.load(r)
    message = reply["choices"][0]["message"]
    text = message.get("content") or ""
    timings = dict(reply.get("timings", {}))
    timings["thought"] = message.get("reasoning_content") or ""
    return text.split("</think>")[-1].strip(), timings


class PhoneLLM:
    """The library's ChatModel, answered by LFM3 on the phone through a variant."""

    def __init__(self, variant, trace=None, gold=""):
        self.variant, self.trace, self.gold = variant, trace, gold
        self.model = "lfm3-phone"

    def chat(self, messages, temperature=None):
        return self.complete(messages, temperature=temperature).content

    def complete(self, messages, tools=None, temperature=None):
        system = "\n\n".join(m["content"] for m in messages if m["role"] == "system")
        rest = [m for m in messages if m["role"] != "system"]
        text = rest[0]["content"] if len(rest) == 1 else "\n".join(f"{m['role']}: {m['content']}" for m in rest)
        extraction = temperature == 0.0 and len(rest) == 1 and '"relations"' in system and '"entities"' in system
        post_fn = None
        if extraction:
            body = self.variant(system, text)
            post_fn = body.pop("_post", None)
        else:
            body = {"messages": [{"role": "system", "content": SYSTEM},
                                 {"role": "user", "content": (system + "\n\n" + text) if system else text}],
                    "temperature": 0, "max_tokens": 768}
        if "_direct" in body:
            out, timings = body["_direct"], {}
        else:
            out, timings = post(body)
        raw = out
        if post_fn:
            out = post_fn(out)
        if self.trace is not None and extraction:
            self.trace.write(json.dumps({"gold": self.gold, "message": text, "raw": raw, "output": out,
                                         "prompt_n": timings.get("prompt_n"), "predicted_n": timings.get("predicted_n"), "thought": timings.get("thought")}) + "\n")
            self.trace.flush()
        return SimpleNamespace(content=out, tool_calls=None)


def run(gold, variant, trace) -> Outcome:
    from relate_memory import Memory
    seconds = []
    with Memory(":memory:", llm=PhoneLLM(variant, trace, gold.name), embedder=HashEmbedder()) as memory:
        for text in gold.messages:
            start = time.perf_counter()
            memory.add(text, user_id="u", session_id="s")
            seconds.append(time.perf_counter() - start)
        facts = memory.facts("u", include_ended=True)
        entities = [r["n"] for r in memory.client.db.run(
            "MATCH (e:Entity {user_id: 'u'}) WHERE NOT (e)-[:MERGED_INTO]->() RETURN e.name AS n")]
        return Outcome(facts=[(f.source, f.type, f.target) for f in facts if f.ended is None],
                       ended=[(f.source, f.type, f.target) for f in facts if f.ended is not None],
                       preferences=[p.preference for p in memory.preferences("u")], entities=entities, seconds=seconds)


def main():
    names = sys.argv[2].split(",")
    only = None
    trace_path = None
    args = sys.argv[3:]
    cases = GOLD
    for i, a in enumerate(args):
        if a == "--set" and args[i + 1] == "heldout":
            from heldout import HELDOUT
            cases = HELDOUT
        if a == "--only": only = set(args[i + 1].split(","))
        if a == "--trace": trace_path = args[i + 1]
    results = {}
    for name in names:
        variant = getattr(variants, name)
        trace = open(trace_path.replace("{v}", name), "w") if trace_path else None
        rows = []
        for g in cases:
            if only and g.name not in only:
                continue
            out = run(g, variant, trace)
            print(f"{name} {g.name}: {out.facts} ended={out.ended} prefs={out.preferences}", flush=True)
            rows.append((g, out))
        results[name] = rows
    score(results)


if __name__ == "__main__":
    main()
