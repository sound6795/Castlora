"""Re-rates puzzles in assets/puzzles.tsv by how much searching Stockfish needs to find each
player move, spread across a range per topic. Ratings are estimates.
Usage: rate_puzzles.py STOCKFISH puzzles.tsv"""
import chess, chess.engine, math, sys
RANGE = {"mate1": (400, 1100), "mate2": (800, 1500), "mate3": (1200, 1900), "mate4": (1500, 2300),
         "tactics": (800, 2100), "endgame": (900, 2100)}
eng = chess.engine.SimpleEngine.popen_uci(sys.argv[1])
eng.configure({"Threads": 1, "Hash": 16})
rows = [l.rstrip("\n").split("\t") for l in open(sys.argv[2]) if l.strip()]
hard = []
for cat, _, fen, moves in rows:
    b = chess.Board(fen); ms = moves.split(); score = 0.0
    for i, u in enumerate(ms):
        if i % 2 == 0:
            found = 23
            for k in range(4, 23):
                if eng.play(b, chess.engine.Limit(nodes=2 ** k)).move.uci() == u:
                    found = k; break
            score += found + (1 if i else 0)
        b.push_uci(u)
    hard.append(score)
out = []
for cat in RANGE:
    idx = sorted([i for i, r in enumerate(rows) if r[0] == cat], key=lambda i: hard[i])
    lo, hi = RANGE[cat]
    for rank, i in enumerate(idx):
        rows[i][1] = str(int(round((lo + (hi - lo) * rank / max(1, len(idx) - 1)) / 5) * 5))
        out.append(rows[i])
open(sys.argv[2], "w").write("".join("\t".join(r) + "\n" for r in out))
eng.quit()
print("rated", len(out))
