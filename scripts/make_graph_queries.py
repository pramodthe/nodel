"""Builds testdata/maya/graph_queries.jsonl: every expected answer is computed from relations_expected.jsonl."""
import json, sys
from collections import defaultdict, deque

root = sys.argv[1]
SYM = {"friend_of", "ex_partner_of", "partner_of", "colleague_of"}
ALIAS = {"Pri": "Priya"}
gold = [json.loads(l) for l in open(f"{root}/testdata/maya/relations_expected.jsonl") if l.strip()]
edges = set()  # (subject, predicate, qualifier, object)
notes = defaultdict(set)
for r in gold:
    s, o = ALIAS.get(r["subject"], r["subject"]), ALIAS.get(r["object"], r["object"])
    e = (s, r["predicate"], r["qualifier"], o); edges.add(e); notes[e].add(r["note"])
adj = defaultdict(set)
for s, p, q, o in edges: adj[s].add(o); adj[o].add(s)

def note_ids(path):
    out = set()
    for a, b in zip(path, path[1:]):
        for (s, p, q, o), ns in notes.items():
            if {s, o} == {a, b}: out |= ns
    return sorted(out)

def shortest(a, b):
    """All shortest typed paths a→b in the gold graph (undirected)."""
    dist, preds, dq = {a: 0}, defaultdict(list), deque([a])
    while dq:
        x = dq.popleft()
        for y in adj[x]:
            if y not in dist: dist[y] = dist[x] + 1; dq.append(y)
            if dist[y] == dist[x] + 1: preds[y].append(x)
    if b not in dist: return []
    def back(n): return [[a]] if n == a else [p + [n] for x in preds[n] for p in back(x)]
    return back(b)

def step(cur, st):
    out = set()
    for s, p, q, o in edges:
        if p != st["predicate"] or (st.get("qualifier") and q != st["qualifier"]): continue
        d = "any" if p in SYM else st["direction"]
        if d in ("out", "any") and s == cur: out.add(o)
        if d in ("in", "any") and o == cur: out.add(s)
    return out

def chain(start, steps):
    cur = {start}
    for st in steps: cur = set().union(*[step(c, st) for c in cur]) if cur else set()
    return sorted(cur - {start})

rows = []
def add(**kw): rows.append(kw)

# 0 hops: entity resolution (name or alias -> one node of the right class)
for name, exp, cls, n, why in [
    ("Priya", "Priya", "Person", ["n29"], "canonical name"),
    ("Pri", "Priya", "Person", ["n22"], "nickname: must be the same node as Priya"),
    ("Aunt Carol", "Aunt Carol", "Person", ["n15"], "title + name"),
    ("Mum", "Mum", "Person", ["n15"], "kinship name"),
    ("me", "me", "Person", [], "the user (self node)"),
    ("Halcyon", "Halcyon", "Organization", ["n16"], "organisation"),
    ("Hove", "Hove", "Place", ["n15"], "place"),
    ("Lighthouse Home Store", "Lighthouse Home Store", "Organization", ["n08"], "shop name written in capitals on the receipt"),
]:
    add(kind="resolve", hops=0, question=f"Who or what is {name}?", name=name, expect=exp, expect_class=cls, notes=n, why=why)

# 1 hop: each gold relationship, asked from its subject
for (s, p, q, o) in sorted(edges, key=lambda e: (e[1], e[0], e[3])):
    add(kind="relation", hops=1, question=f"How is {s} related to {o}?", **{"from": s}, predicate=p, qualifier=q, to=o,
        direction="any" if p in SYM else "out", notes=sorted(notes[(s, p, q, o)]))

# 2+ hops: typed patterns (chains)
for question, start, steps in [
    ("Where does Mum's sister live?", "Mum", [{"predicate": "family_of", "qualifier": "sister", "direction": "in"}, {"predicate": "lives_in", "direction": "out"}]),
    ("Who is my mum's sister?", "me", [{"predicate": "family_of", "qualifier": "mother", "direction": "in"}, {"predicate": "family_of", "qualifier": "sister", "direction": "in"}]),
    ("Who works at my client?", "me", [{"predicate": "client_of", "direction": "in"}, {"predicate": "works_at", "direction": "in"}]),
    ("Who is my friend's ex?", "me", [{"predicate": "friend_of", "direction": "any"}, {"predicate": "ex_partner_of", "direction": "any"}]),
    ("What does my friend own?", "me", [{"predicate": "friend_of", "direction": "any"}, {"predicate": "owns", "direction": "out"}]),
    ("Who are my friends' friends?", "me", [{"predicate": "friend_of", "direction": "any"}, {"predicate": "friend_of", "direction": "any"}]),
    ("Who is Rosa's brother friends with?", "Rosa", [{"predicate": "family_of", "qualifier": "sister", "direction": "out"}, {"predicate": "friend_of", "direction": "any"}]),
    ("Whose sister is friends-of-a-friend with me?", "me", [{"predicate": "friend_of", "direction": "any"}, {"predicate": "friend_of", "direction": "any"}, {"predicate": "family_of", "qualifier": "sister", "direction": "in"}]),
    ("Where does my aunt live?", "me", [{"predicate": "family_of", "qualifier": "aunt", "direction": "in"}, {"predicate": "lives_in", "direction": "out"}]),
]:
    exp = chain(start, steps)
    assert exp, question
    add(kind="chain", hops=len(steps), question=question, **{"from": start}, steps=steps, expect=exp, notes=[])

# 2+ hops: shortest connection between two entities
for a, b in [("me", "Daniel"), ("me", "Gemma"), ("me", "Hove"), ("Rosa", "Priya"), ("Mum", "Priya"), ("Mum", "Hove"),
             ("me", "Rosa"), ("Gemma", "Priya"), ("Rosa", "Sam"), ("Mum", "Daniel"), ("Rosa", "The Overstory"),
             ("Rosa", "Mum"), ("Gemma", "Daniel"), ("Hove", "Rosa")]:
    ps = shortest(a, b); assert ps, (a, b)
    add(kind="path", hops=len(ps[0]) - 1, question=("How am I" if a == "me" else f"How is {a}") + f" connected to {b}?", **{"from": a}, to=b, expect_paths=ps, notes=note_ids(ps[0]))
# Negatives: nothing in the notes links these, so there must be no typed path.
for a, b in [("Rosa", "Lighthouse Home Store"), ("Gemma", "Brighton")]:
    assert not shortest(a, b)
    add(kind="path", hops=None, question=f"How is {a} connected to {b}?", **{"from": a}, to=b, expect_paths=[], notes=[])

for i, r in enumerate(rows, 1): r["id"] = f"g{i:02d}"
keys = ["id", "kind", "hops", "question"]
with open(f"{root}/testdata/maya/graph_queries.jsonl", "w") as f:
    for r in rows: f.write(json.dumps({**{k: r[k] for k in keys}, **{k: v for k, v in r.items() if k not in keys}}, ensure_ascii=False) + "\n")
from collections import Counter
print(len(rows), "queries;", dict(Counter((r["kind"], r["hops"]) for r in rows)))
