"""Builds assets/book.tsv from the Lichess chess-openings list (CC0).
Each line: position key, then the opening name if a named line ends there."""
import chess, glob, sys
names = {}
for f in sorted(glob.glob(sys.argv[1] + "/*.tsv")):
    for row in open(f).read().splitlines()[1:]:
        eco, name, pgn = row.split("\t")[:3]
        b = chess.Board()
        for san in pgn.split():
            if san[0].isdigit():
                continue
            b.push_san(san)
            names.setdefault(b.epd(en_passant="xfen"), "")
        names[b.epd(en_passant="xfen")] = name
with open(sys.argv[2], "w") as out:
    for k in sorted(names):
        out.write(k + "\t" + names[k] + "\n")
print(len(names), "positions")
