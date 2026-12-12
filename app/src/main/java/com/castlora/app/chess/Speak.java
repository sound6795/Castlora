package com.castlora.app.chess;

import java.util.List;

/** Turns positions and moves into plain sentences. */
public final class Speak {
    private static final String[] NAMES = {"", "pawn", "knight", "bishop", "rook", "queen", "king"};

    private Speak() {}

    public static String piece(int type) { return NAMES[Math.abs(type)]; }

    public static String colourPiece(int p) { return (p > 0 ? "white " : "black ") + piece(p); }

    private static String cap(String s) { return Character.toUpperCase(s.charAt(0)) + s.substring(1); }

    /** For example "Knight from b1 to d2" or "Pawn takes d5, check". */
    public static String move(Position p, Move m) {
        StringBuilder s = new StringBuilder();
        if (p.isCastle(m)) {
            s.append(m.to > m.from ? "Castles king side" : "Castles queen side");
        } else {
            int type = Math.abs(p.board[m.from]);
            s.append(cap(piece(type)));
            boolean sameTarget = false;
            for (Move o : p.legalMoves())
                if (o.to == m.to && o.from != m.from && Math.abs(p.board[o.from]) == type) sameTarget = true;
            if (sameTarget) s.append(" from ").append(Position.name(m.from));
            s.append(p.isCapture(m) ? " takes " : " to ").append(Position.name(m.to));
            if (p.isEnPassant(m)) s.append(" en passant");
            if (m.promo != 0) s.append(", promotes to ").append(piece(m.promo));
        }
        Position n = p.make(m);
        if (n.inCheck()) s.append(n.legalMoves().isEmpty() ? ", checkmate" : ", check");
        return s.toString();
    }

    /** All pieces of one colour, king first. */
    public static String army(Position p, boolean white) {
        StringBuilder s = new StringBuilder(white ? "White: " : "Black: ");
        boolean first = true;
        for (int type = Position.KING; type >= Position.PAWN; type--) {
            StringBuilder squares = new StringBuilder();
            int count = 0;
            for (int i = 0; i < 64; i++) {
                if (p.board[i] == (white ? type : -type)) {
                    squares.append(count == 0 ? "" : ", ").append(Position.name(i));
                    count++;
                }
            }
            if (count == 0) continue;
            s.append(first ? "" : "; ").append(piece(type)).append(count > 1 ? "s " : " ").append(squares);
            first = false;
        }
        return s.append('.').toString();
    }

    public static String where(Position p, boolean white, int type) {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < 64; i++)
            if (p.board[i] == (white ? type : -type)) s.append(s.length() == 0 ? "" : ", ").append(Position.name(i));
        String who = (white ? "White " : "Black ") + piece(type);
        return s.length() == 0 ? who + ": none on the board." : who + " on " + s + ".";
    }

    public static String square(Position p, int sq) {
        return Position.name(sq) + ", " + (p.board[sq] == 0 ? "empty" : colourPiece(p.board[sq]));
    }

    public static String targets(Position p, int from, List<Move> legal) {
        StringBuilder s = new StringBuilder();
        for (Move m : legal) {
            String t = Position.name(m.to);
            if (m.from == from && s.indexOf(t) < 0) s.append(s.length() == 0 ? "" : ", ").append(t);
        }
        return s.length() == 0 ? "It has no legal moves." : "Can go to " + s + ".";
    }
}
