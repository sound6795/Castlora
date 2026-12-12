"""Finds and proves puzzles with Stockfish.

Usage: make_puzzles.py STOCKFISH OPENINGS_DIR OUT.jsonl WORKER_SEED CATEGORIES
Each puzzle: every move the player must find is the only good move.
"""
import chess, chess.engine, glob, json, random, sys, time

SF, OPEN_DIR, OUT, SEED, CATS = sys.argv[1], sys.argv[2], sys.argv[3], int(sys.argv[4]), sys.argv[5].split(",")
TARGET = 50
random.seed(SEED)

lines = []
for f in sorted(glob.glob(OPEN_DIR + "/*.tsv")):
    for row in open(f).read().splitlines()[1:]:
        lines.append(row.split("\t")[2])

def engine():
    e = chess.engine.SimpleEngine.popen_uci(SF)
    e.configure({"Threads": 1, "Hash": 64})
    return e

player, judge = engine(), engine()
counts = {c: 0 for c in CATS}
for line in open(OUT) if __import__("os").path.exists(OUT) else []:
    p = json.loads(line)
    if p["cat"] in counts: counts[p["cat"]] += 1
seen = set()

def scores(board, nodes, multipv=2):
    info = judge.analyse(board, chess.engine.Limit(nodes=nodes), multipv=multipv)
    return [(i["score"].relative, i["pv"]) for i in info if "pv" in i]

def cp(s):
    return s.score(mate_score=100000)

def pieces(board):
    return sum(len(board.pieces(t, c)) for t in (chess.KNIGHT, chess.BISHOP, chess.ROOK, chess.QUEEN) for c in (True, False))

def mate_line(board, n):
    """The player's moves and best defence, if every non-final move is the only mate in time."""
    b = board.copy()
    line = []
    for k in range(n, 0, -1):
        res = scores(b, 1500000)
        if not res or res[0][0].mate() != k:
            return None
        if k > 1 and len(res) > 1 and res[1][0].mate() is not None and 0 < res[1][0].mate() <= k:
            return None
        u = res[0][1][0]
        b.push(u)
        line.append(u)
        if k == 1:
            return line if b.is_checkmate() else None
        reply = scores(b, 600000, 1)[0][1][0]
        b.push(reply)
        line.append(reply)
    return None

def gain_line(board, max_moves):
    b = board.copy()
    line = []
    for step in range(max_moves):
        res = scores(b, 1200000)
        if not res:
            break
        s1 = cp(res[0][0]); s2 = cp(res[1][0]) if len(res) > 1 else -100000
        if s1 < 250 or s1 - s2 < 200 or (step == 0 and s2 > 80):
            break
        if res[0][0].mate() is not None and 0 < res[0][0].mate() <= 4 and step == 0:
            return None  # belongs to the mate categories
        if line:
            line.append(pending)
        u = res[0][1][0]
        b.push(u)
        line.append(u)
        if b.is_game_over():
            break
        pending = scores(b, 600000, 1)[0][1][0]
        b.push(pending)
    return line or None

def rating(board, first, base, moves):
    found = 20
    for d in range(18, 0, -1):
        if judge.play(board, chess.engine.Limit(depth=d)).move != first:
            break
        found = d
    return max(500, min(2600, base + 55 * found + 120 * (moves - 1)))

BASE = {"mate1": 450, "mate2": 800, "mate3": 1150, "mate4": 1450, "tactics": 750, "endgame": 850}

def save(cat, board, line):
    r = rating(board, line[0], BASE[cat], (len(line) + 1) // 2)
    with open(OUT, "a") as f:
        f.write(json.dumps({"cat": cat, "fen": board.fen(), "moves": " ".join(m.uci() for m in line), "rating": r}) + "\n")
    counts[cat] += 1
    print(cat, counts, flush=True)

start = time.time()
game = 0
while any(counts[c] < TARGET for c in CATS):
    game += 1
    board = chess.Board()
    for san in random.choice(lines).split():
        if not san[0].isdigit():
            board.push_san(san)
    taken = set()
    skill = random.randint(0, 9)
    for ply in range(220):
        if board.is_game_over():
            break
        epd = board.epd()
        if board.ply() >= 14 and epd not in seen:
            seen.add(epd)
            res = scores(board, 60000)
            if res:
                m = res[0][0].mate()
                s1 = cp(res[0][0]); s2 = cp(res[1][0]) if len(res) > 1 else -100000
                if m is not None and 1 <= m <= 4:
                    cat = "mate%d" % m
                    if cat in counts and counts[cat] < TARGET and cat not in taken:
                        line = mate_line(board, m)
                        if line:
                            save(cat, board, line); taken.add(cat)
                elif s1 >= 250 and s2 <= 80:
                    end = pieces(board) <= 4 and len(board.piece_map()) <= 14
                    cat = "endgame" if end else ("tactics" if pieces(board) >= 6 else None)
                    if cat in counts and counts[cat] < TARGET and cat not in taken:
                        line = gain_line(board, 3)
                        if line:
                            save(cat, board, line); taken.add(cat)
        player.configure({"Skill Level": skill})
        board.push(player.play(board, chess.engine.Limit(nodes=3000)).move)
print("done", counts, "games", game, "seconds", int(time.time() - start), flush=True)
player.quit(); judge.quit()
