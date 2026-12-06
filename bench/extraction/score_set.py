"""Score Nodel's on-phone results (brain2_<how>_results.json) against relate-memory's gold set or the held-out set.

Usage: python score_set.py <learn_neo4j dir> <name>=<results.json> ...
"""
import json, sys
from pathlib import Path
sys.path.insert(0, sys.argv[1]); sys.path.insert(0, str(Path(__file__).parent))
from evals.extractors import GOLD, Outcome, score  # noqa: E402
from heldout import HELDOUT  # noqa: E402
by_name = {g.name: g for g in GOLD + HELDOUT}
results = {}
for arg in sys.argv[2:]:
    name, path = arg.split("=", 1)
    rows = []
    for r in next(iter(json.load(open(path)).values())):
        rows.append((by_name[r["gold"]], Outcome([tuple(f) for f in r["facts"]], [tuple(f) for f in r["ended"]],
                                                 r["preferences"], r["entities"], r["seconds"])))
    results[name] = rows
score(results)
