"""Score d1's routing: top choice, top two, and yes/no per graph agent."""
import json
import sys
from collections import Counter

rows = json.load(open(sys.argv[1]))
single = [r for r in rows if len(r["agents"]) == 1]
two = [r for r in rows if len(r["agents"]) == 2]

def top(r, n=1):
    return [k for k, _ in sorted(r["p"].items(), key=lambda kv: -kv[1])[:n]]

ok = [r for r in single if top(r)[0] in r["agents"] + r["also_ok"]]
print(f"single, top choice right: {len(ok)}/{len(single)}")
by = Counter(); wrong = Counter()
for r in single:
    by[r["agents"][0]] += 1
    if top(r)[0] not in r["agents"] + r["also_ok"]:
        wrong[r["agents"][0]] += 1
print("  wrong by agent:", {k: f"{wrong[k]}/{by[k]}" for k in by})
for r in single:
    if top(r)[0] not in r["agents"] + r["also_ok"]:
        print(f"   {r['id']:4} want {r['agents'][0]:8} got {top(r)[0]:8} {r['p'][top(r)[0]]:.2f}  {r['text']}")
print(f"two-agent, both in top two: {sum(set(top(r, 2)) == set(r['agents']) for r in two)}/{len(two)}")
for r in two:
    print(f"   {r['id']} want {'+'.join(r['agents']):18} top {[(k, round(r['p'][k], 2)) for k in top(r, 3)]}")
# A second agent when the second choice scores at least t.
for t in [0.05, 0.1, 0.15, 0.2, 0.3]:
    picks = lambda r: [k for i, k in enumerate(top(r, 2)) if i == 0 or r["p"][k] >= t]
    s_extra = sum(len(picks(r)) > 1 for r in single)
    t_both = sum(set(picks(r)) == set(r["agents"]) for r in two)
    print(f"  second agent at p >= {t}: two-agent both {t_both}/{len(two)}; single messages given two {s_extra}/{len(single)}")
if rows[0].get("y"):
    print("yes/no per graph agent:")
    G = ["health", "finance", "personal", "notes"]
    for t in [0.3, 0.5, 0.7]:
        def got(r): return {k for k in G if r["y"][k] >= t}
        exact_single = sum(bool(got(r) == {a for a in r["agents"] if a in G} or (got(r) and got(r) <= set(r["agents"] + r["also_ok"]))) for r in single)
        t_both = sum(set(r["agents"]) <= got(r) for r in two)
        t_exact = sum(set(r["agents"]) == got(r) for r in two)
        print(f"  at {t}: single right set {exact_single}/{len(single)}; two-agent both {t_both}/{len(two)} (exactly {t_exact})")
