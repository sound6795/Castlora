"""Merges generator output into assets/puzzles.tsv: 50 per topic, no repeats, easiest first."""
import json, sys
CATS = ["mate1", "mate2", "mate3", "mate4", "tactics", "endgame"]
seen, by = set(), {c: [] for c in CATS}
for f in sys.argv[2:]:
    for line in open(f):
        p = json.loads(line)
        key = " ".join(p["fen"].split()[:4])
        if key in seen or p["cat"] not in by: continue
        seen.add(key); by[p["cat"]].append(p)
with open(sys.argv[1], "w") as out:
    for c in CATS:
        chosen = sorted(by[c][:50], key=lambda p: p["rating"])
        for p in chosen:
            out.write("\t".join([c, str(p["rating"]), p["fen"], p["moves"]]) + "\n")
        print(c, len(chosen), "ratings", chosen[0]["rating"] if chosen else "-", "to", chosen[-1]["rating"] if chosen else "-")
