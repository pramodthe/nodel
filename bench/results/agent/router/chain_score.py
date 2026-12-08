"""Score today's chain from the route-chain spike's log against the labels."""
import json
import re
import sys

labels = {json.loads(l)["id"]: json.loads(l) for f in sys.argv[2:] for l in open(f) if l.strip()}
L = re.compile(r"\[route\] (\w+) [✓✗] want (\S+) · first (\w+)(?:\(([\w]+)\))? · graph agents (\S+) · (\d+) ms")
S = re.compile(r"\[route\] (\w+)   (\w+) said: (.*)$")
rows, said = {}, {}
for l in open(sys.argv[1]):
    m = L.search(l)
    if m:
        rows[m.group(1)] = {"first": m.group(3), "by": m.group(4), "graph": [] if m.group(5) == "none" else m.group(5).split(","), "ms": int(m.group(6))}
    m = S.search(l)
    if m:
        said.setdefault(m.group(1), {})[m.group(2)] = m.group(3)
single = [i for i in rows if len(labels[i]["agents"]) == 1]
two = [i for i in rows if len(labels[i]["agents"]) == 2]
ok = lambda i: rows[i]["first"] in labels[i]["agents"] + labels[i]["also_ok"]
print(f"one agent wanted: first to answer right {sum(map(ok, single))}/{len(single)}")
by_set = {}
for i in single:
    s = labels[i]["set"]; by_set.setdefault(s, [0, 0]); by_set[s][1] += 1; by_set[s][0] += ok(i)
print("  by set:", ", ".join(f"{s} {a}/{b}" for s, (a, b) in by_set.items()))
for i in single:
    if not ok(i):
        print(f"   ✗ {i:4} want {labels[i]['agents'][0]:8} got {rows[i]['first']:8} ({rows[i]['by'] or 'graph'})  {labels[i]['text']}")
        for k, v in said.get(i, {}).items():
            print(f"        {k}: {v[:150]}")
multi = [i for i in single if len(rows[i]["graph"]) > 1]
print(f"one-agent messages where more than one graph agent answered: {multi}")
print(f"two agents wanted: both graph agents answered the whole question in "
      f"{sum(set(labels[i]['agents']) <= set(rows[i]['graph']) for i in two)}/{len(two)}")
for i in two:
    print(f"   {i} want {'+'.join(labels[i]['agents']):17} first {rows[i]['first']:8} graph {','.join(rows[i]['graph']) or '-'}")
    for k, v in said.get(i, {}).items():
        print(f"        {k}: {v[:170]}")
