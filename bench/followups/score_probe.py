"""Score the follow-up probe (`--es spike followups-probe`) against the labels, matching each label to a record by sentence.

The probe writes every Promise and Deadline record of Plans' graph on the phone, and every promise in a text or email of
the Activity log, with what the follow-up rules decided for it. A label is matched to the probe's item whose sentence
contains the label's sentence (or the other way round), after both are lower-cased and their spaces made one; items no
label matches are listed, since a record the labels didn't foresee can still be a wrong ask.

Scores, as FollowUpDevTest prints them: asks (precision: of the items asked about, how many the labels say to ask;
recall: of the labelled asks, how many were asked; and how many on the labelled day), and kept (the same for "kept").
A label whose sentence gave several records counts as asked if any of them is asked.

Usage: python3 score_probe.py <followups-probe.jsonl> <labels.jsonl> [<labels.jsonl>…]
"""
import json
import re
import sys


def norm(text):
    """Return text lower-cased, curly quotes straight, spaces made one."""
    return re.sub(r"\s+", " ", text.lower().replace("’", "'").replace("—", "-")).strip()


def main():
    items = [json.loads(line) for line in open(sys.argv[1]) if line.strip()]
    used = set()
    for path in sys.argv[2:]:
        labels = [json.loads(line) for line in open(path) if line.strip()]
        rows = []
        for label in labels:
            sentence = norm(label.get("sentence") or label.get("text") or "")
            if label.get("source") == "action":
                found = [i for i in items if i["kind"] == "MESSAGE" and sentence and sentence in norm(i["sentence"])]
            else:
                found = [i for i in items if i["kind"] != "MESSAGE" and sentence and (sentence in norm(i["sentence"]) or norm(i["sentence"]) in sentence)]
            # Two records from one long sentence (a voice note): keep the one whose words are the label's.
            if len(found) > 1 and label.get("what"):
                want = set(re.findall(r"[a-z]+", label["what"].lower()))
                best = max(len(want & set(re.findall(r"[a-z]+", i["what"].lower()))) for i in found)
                found = [i for i in found if len(want & set(re.findall(r"[a-z]+", i["what"].lower()))) == best]
            used.update(i["id"] for i in found)
            decisions = [i["decision"] for i in found]
            decided = "ask" if "ask" in decisions else "kept" if "kept" in decisions else (decisions[0] if decisions else "no item")
            rows.append((label, found, decided))
        asked = [r for r in rows if r[2] == "ask"]
        right = [r for r in asked if r[0]["verdict"] == "ask"]
        on_day = [r for r in right if any(i.get("ask_on") == r[0].get("ask_on") for i in r[1] if i["decision"] == "ask")]
        kept = [r for r in rows if r[2] == "kept"]
        kept_right = [r for r in kept if r[0]["verdict"] == "kept"]
        n_ask = sum(1 for r in rows if r[0]["verdict"] == "ask")
        n_kept = sum(1 for r in rows if r[0]["verdict"] == "kept")
        print(f"## {path}")
        print(f"asks: precision {len(right)}/{len(asked)}, recall {len(right)}/{n_ask}, on the labelled day {len(on_day)}/{len(right)}")
        print(f"kept: precision {len(kept_right)}/{len(kept)}, recall {len(kept_right)}/{n_kept}")
        for label, found, decided in rows:
            mark = "" if decided == label["verdict"] or (label["verdict"] in ("same", "skip") and decided in ("same", "skip", "no item")) else "  ✗"
            detail = "; ".join(f"{i['decision']} {i.get('ask_on', '')} {i.get('question', '') or i.get('why', '') or i.get('evidence', '')[:50]}".strip()
                               for i in found) or "no record"
            print(f"  {label['id']} label {label['verdict']} {label.get('ask_on', '')} · probe {detail}{mark}")
        print()
    unmatched = [i for i in items if i["id"] not in used and i["decision"] == "ask"]
    if unmatched:
        print("## asks no label matched")
        for i in unmatched:
            print(f"  {i['id']} {i['kind']} {i.get('ask_on')} \"{i.get('question')}\" · {i['sentence'][:100]}")


if __name__ == "__main__":
    main()
