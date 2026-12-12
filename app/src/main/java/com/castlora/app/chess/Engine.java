package com.castlora.app.chess;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Random;

/** A small alpha-beta engine. Strong enough for beginners and club players. */
public final class Engine {
    public static final int MATE = 100000;
    private static final int[] VALUE = {0, 100, 320, 330, 500, 900, 0};
    // Level 1..8: search depth, thinking time in ms, random noise in centipawns.
    private static final int[] DEPTH = {1, 1, 2, 3, 3, 4, 5, 20};
    private static final int[] TIME = {300, 400, 600, 900, 1200, 1800, 2500, 4000};
    private static final int[] NOISE = {500, 220, 140, 90, 40, 15, 0, 0};

    private final Random random = new Random();
    private long deadline;
    private boolean stopped;

    public static final class Result {
        public final Move move;
        public final int score; // centipawns for the side to move
        public Result(Move move, int score) { this.move = move; this.score = score; }
    }

    private static final class Timeout extends RuntimeException {}

    public void stop() { stopped = true; }

    public Move choose(Position p, int level) {
        int i = Math.max(1, Math.min(8, level)) - 1;
        return search(p, DEPTH[i], TIME[i], NOISE[i]).move;
    }

    public Result search(Position p, int maxDepth, int millis, int noise) {
        stopped = false;
        deadline = System.currentTimeMillis() + millis;
        List<Move> moves = p.legalMoves();
        if (moves.isEmpty()) return new Result(null, p.inCheck() ? -MATE : 0);
        order(p, moves);
        Move best = moves.get(0);
        int bestScore = evaluate(p);
        for (int depth = 1; depth <= maxDepth; depth++) {
            Move found = null;
            int foundScore = -MATE * 2, alpha = -MATE * 2;
            try {
                for (Move m : moves) {
                    // With noise every root move needs an exact score, so no root pruning.
                    int s = -negamax(p.make(m), depth - 1, -MATE * 2, noise > 0 ? MATE * 2 : -alpha, 1, depth > 1);
                    if (noise > 0 && Math.abs(s) < MATE / 2) s += random.nextInt(noise + 1) - noise / 2;
                    if (s > foundScore) { foundScore = s; found = m; }
                    if (s > alpha) alpha = s;
                }
            } catch (Timeout t) {
                break;
            }
            best = found;
            bestScore = foundScore;
            moves.remove(best);
            moves.add(0, best);
            if (Math.abs(bestScore) > MATE / 2) break;
        }
        return new Result(best, bestScore);
    }

    private int negamax(Position p, int depth, int alpha, int beta, int ply, boolean timed) {
        if (stopped || (timed && System.currentTimeMillis() > deadline)) throw new Timeout();
        if (depth <= 0) return quiesce(p, alpha, beta, 0);
        List<Move> moves = p.legalMoves();
        if (moves.isEmpty()) return p.inCheck() ? -MATE + ply : 0;
        if (p.halfmove >= 100 || p.insufficientMaterial()) return 0;
        order(p, moves);
        for (Move m : moves) {
            int s = -negamax(p.make(m), depth - 1, -beta, -alpha, ply + 1, timed);
            if (s >= beta) return s;
            if (s > alpha) alpha = s;
        }
        return alpha;
    }

    private int quiesce(Position p, int alpha, int beta, int ply) {
        int stand = evaluate(p);
        if (stand >= beta || ply >= 6) return stand;
        if (stand > alpha) alpha = stand;
        List<Move> moves = p.legalMoves();
        if (moves.isEmpty()) return p.inCheck() ? -MATE + 50 : 0;
        order(p, moves);
        for (Move m : moves) {
            if (!p.isCapture(m) && m.promo == 0) continue;
            int s = -quiesce(p.make(m), -beta, -alpha, ply + 1);
            if (s >= beta) return s;
            if (s > alpha) alpha = s;
        }
        return alpha;
    }

    private static void order(final Position p, List<Move> moves) {
        Collections.sort(moves, new Comparator<Move>() {
            @Override public int compare(Move a, Move b) { return gain(p, b) - gain(p, a); }
        });
    }

    private static int gain(Position p, Move m) {
        int g = m.promo == 0 ? 0 : VALUE[m.promo];
        if (p.board[m.to] != 0) g += 10 * VALUE[Math.abs(p.board[m.to])] - VALUE[Math.abs(p.board[m.from])] / 10;
        return g;
    }

    /** Material and simple placement, from the point of view of the side to move. */
    static int evaluate(Position p) {
        int material = 0;
        for (int sq = 0; sq < 64; sq++) {
            int t = Math.abs(p.board[sq]);
            if (t > 1 && t < 6) material += VALUE[t];
        }
        boolean endgame = material <= 2600;
        int score = 0;
        for (int sq = 0; sq < 64; sq++) {
            int piece = p.board[sq];
            if (piece == 0) continue;
            int t = Math.abs(piece);
            int f = sq % 8, r = piece > 0 ? sq / 8 : 7 - sq / 8;
            int centre = 6 - Math.abs(2 * f - 7) / 2 - Math.abs(2 * r - 7) / 2; // 0 corner, 6 centre
            int v = VALUE[t];
            if (t == Position.PAWN) v += (r - 1) * (endgame ? 12 : 4) + (f >= 2 && f <= 5 ? r * 4 : 0);
            else if (t == Position.KNIGHT) v += centre * 9 - 25;
            else if (t == Position.BISHOP) v += centre * 5 - 12 - (r == 0 ? 10 : 0);
            else if (t == Position.ROOK) v += r == 6 ? 20 : 0;
            else if (t == Position.QUEEN) v += centre * 2;
            else v += endgame ? centre * 10 : (r == 0 ? 20 : -r * 15) + (f <= 2 || f >= 6 ? 25 : 0);
            score += piece > 0 ? v : -v;
        }
        return p.whiteToMove ? score : -score;
    }

    // ----- Exact mate solving, used by puzzles -----

    /** First moves that force mate within the given number of moves. */
    public static List<Move> mates(Position p, int inMoves) {
        List<Move> out = new ArrayList<Move>();
        for (Move m : p.legalMoves()) if (forces(p.make(m), inMoves - 1)) out.add(m);
        return out;
    }

    /** True if the side to move is mated now, or after every reply the attacker mates in time. */
    private static boolean forces(Position defender, int movesLeft) {
        List<Move> replies = defender.legalMoves();
        if (replies.isEmpty()) return defender.inCheck();
        if (movesLeft == 0) return false;
        for (Move r : replies) {
            Position next = defender.make(r);
            boolean found = false;
            for (Move m : next.legalMoves()) {
                if (forces(next.make(m), movesLeft - 1)) { found = true; break; }
            }
            if (!found) return false;
        }
        return true;
    }
}
