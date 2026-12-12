package com.castlora.app.chess;

import java.util.ArrayList;
import java.util.List;

/** The move history of one game, and its result. */
public final class Game {
    private final List<Position> positions = new ArrayList<Position>();
    private final List<Move> moves = new ArrayList<Move>();

    public Game() { this(Position.START); }

    public Game(String fen) { positions.add(Position.fromFen(fen)); }

    public Position position() { return positions.get(positions.size() - 1); }

    public Position positionAt(int ply) { return positions.get(ply); }

    public int plies() { return moves.size(); }

    public Move move(int index) { return moves.get(index); }

    public boolean play(Move m) {
        if (!position().legalMoves().contains(m)) return false;
        positions.add(position().make(m));
        moves.add(m);
        return true;
    }

    public void undo() {
        if (moves.isEmpty()) return;
        moves.remove(moves.size() - 1);
        positions.remove(positions.size() - 1);
    }

    /** Null while the game is still going, otherwise a sentence that can be spoken. */
    public String result() {
        Position p = position();
        if (p.legalMoves().isEmpty()) {
            if (!p.inCheck()) return "Draw by stalemate.";
            return (p.whiteToMove ? "Black" : "White") + " wins by checkmate.";
        }
        if (p.insufficientMaterial()) return "Draw: not enough pieces to checkmate.";
        if (p.halfmove >= 100) return "Draw by the fifty move rule.";
        int seen = 0;
        String key = p.key();
        for (Position old : positions) if (old.key().equals(key)) seen++;
        return seen >= 3 ? "Draw by threefold repetition." : null;
    }

    public String uciList() {
        StringBuilder s = new StringBuilder();
        for (Move m : moves) s.append(s.length() == 0 ? "" : " ").append(m.uci());
        return s.toString();
    }

    public static Game fromUci(String fen, String list) {
        Game g = new Game(fen);
        for (String u : list.trim().split("\\s+")) {
            if (u.isEmpty()) continue;
            boolean ok = false;
            for (Move m : g.position().legalMoves()) {
                if (m.uci().equals(u)) { ok = g.play(m); break; }
            }
            if (!ok) break;
        }
        return g;
    }
}
