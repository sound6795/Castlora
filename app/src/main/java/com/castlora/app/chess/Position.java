package com.castlora.app.chess;

import java.util.ArrayList;
import java.util.List;

/** An immutable-by-convention chess position with full legal move generation. */
public final class Position {
    public static final int PAWN = 1, KNIGHT = 2, BISHOP = 3, ROOK = 4, QUEEN = 5, KING = 6;
    public static final String START = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1";
    private static final int[][] KNIGHT_STEPS = {{1,2},{2,1},{2,-1},{1,-2},{-1,-2},{-2,-1},{-2,1},{-1,2}};
    private static final int[][] KING_STEPS = {{1,0},{1,1},{0,1},{-1,1},{-1,0},{-1,-1},{0,-1},{1,-1}};
    private static final int[][] DIAGONAL = {{1,1},{-1,1},{-1,-1},{1,-1}};
    private static final int[][] STRAIGHT = {{1,0},{0,1},{-1,0},{0,-1}};

    /** Positive = white, negative = black, 0 = empty. */
    public final int[] board = new int[64];
    public boolean whiteToMove = true;
    public int castling; // 1 = K, 2 = Q, 4 = k, 8 = q
    public int ep = -1;
    public int halfmove;
    public int fullmove = 1;

    private Position() {}

    public static String name(int sq) {
        return "" + (char) ('a' + sq % 8) + (char) ('1' + sq / 8);
    }

    public static int square(String name) {
        return (name.charAt(1) - '1') * 8 + (name.charAt(0) - 'a');
    }

    public static Position fromFen(String fen) {
        Position p = new Position();
        String[] parts = fen.trim().split("\\s+");
        int rank = 7, file = 0;
        for (char c : parts[0].toCharArray()) {
            if (c == '/') { rank--; file = 0; }
            else if (Character.isDigit(c)) file += c - '0';
            else {
                int type = "pnbrqk".indexOf(Character.toLowerCase(c)) + 1;
                p.board[rank * 8 + file++] = Character.isUpperCase(c) ? type : -type;
            }
        }
        p.whiteToMove = parts[1].equals("w");
        if (parts[2].contains("K")) p.castling |= 1;
        if (parts[2].contains("Q")) p.castling |= 2;
        if (parts[2].contains("k")) p.castling |= 4;
        if (parts[2].contains("q")) p.castling |= 8;
        p.ep = parts[3].equals("-") ? -1 : square(parts[3]);
        if (parts.length > 4) p.halfmove = Integer.parseInt(parts[4]);
        if (parts.length > 5) p.fullmove = Integer.parseInt(parts[5]);
        return p;
    }

    /** Placement, side, castling and en passant: enough to detect repetition. */
    public String key() {
        StringBuilder s = new StringBuilder(72);
        for (int i = 0; i < 64; i++) s.append((char) ('g' + board[i]));
        s.append(whiteToMove ? 'w' : 'b').append(castling).append(',').append(epCapturable() ? ep : -1);
        return s.toString();
    }

    /** Full FEN, for the Stockfish engine. */
    public String fen() {
        return bookKey() + " " + halfmove + " " + fullmove;
    }

    /** Placement, side, castling and en passant (only when a pawn can take): matches assets/book.tsv. */
    public String bookKey() {
        StringBuilder s = new StringBuilder(80);
        for (int r = 7; r >= 0; r--) {
            int gap = 0;
            for (int f = 0; f < 8; f++) {
                int x = board[r * 8 + f];
                if (x == 0) { gap++; continue; }
                if (gap > 0) s.append(gap);
                gap = 0;
                char c = "pnbrqk".charAt(Math.abs(x) - 1);
                s.append(x > 0 ? Character.toUpperCase(c) : c);
            }
            if (gap > 0) s.append(gap);
            if (r > 0) s.append('/');
        }
        s.append(whiteToMove ? " w " : " b ");
        String c = ((castling & 1) != 0 ? "K" : "") + ((castling & 2) != 0 ? "Q" : "")
                + ((castling & 4) != 0 ? "k" : "") + ((castling & 8) != 0 ? "q" : "");
        s.append(c.isEmpty() ? "-" : c).append(' ').append(epCapturable() ? name(ep) : "-");
        return s.toString();
    }

    public boolean isEnPassant(Move m) {
        return m.to == ep && Math.abs(board[m.from]) == PAWN && board[m.to] == 0;
    }

    /** The square of the pawn taken by an en passant move. */
    public int enPassantVictim() {
        return ep < 0 ? -1 : ep + (whiteToMove ? -8 : 8);
    }

    public Move parse(String uci) {
        for (Move m : legalMoves()) if (m.uci().equals(uci)) return m;
        return null;
    }

    private boolean epCapturable() {
        if (ep < 0) return false;
        int side = whiteToMove ? 1 : -1;
        int r = ep / 8 - side, f = ep % 8;
        for (int df = -1; df <= 1; df += 2) {
            int nf = f + df;
            if (nf >= 0 && nf < 8 && board[r * 8 + nf] == side * PAWN) return true;
        }
        return false;
    }

    private static boolean on(int f, int r) { return f >= 0 && f < 8 && r >= 0 && r < 8; }

    public boolean attacked(int sq, boolean byWhite) {
        int side = byWhite ? 1 : -1;
        int f = sq % 8, r = sq / 8;
        int pr = r - side;
        if (on(f - 1, pr) && board[pr * 8 + f - 1] == side * PAWN) return true;
        if (on(f + 1, pr) && board[pr * 8 + f + 1] == side * PAWN) return true;
        for (int[] d : KNIGHT_STEPS)
            if (on(f + d[0], r + d[1]) && board[(r + d[1]) * 8 + f + d[0]] == side * KNIGHT) return true;
        for (int[] d : KING_STEPS)
            if (on(f + d[0], r + d[1]) && board[(r + d[1]) * 8 + f + d[0]] == side * KING) return true;
        return rayHits(f, r, DIAGONAL, side * BISHOP, side * QUEEN)
                || rayHits(f, r, STRAIGHT, side * ROOK, side * QUEEN);
    }

    private boolean rayHits(int f, int r, int[][] dirs, int a, int b) {
        for (int[] d : dirs) {
            int x = f + d[0], y = r + d[1];
            while (on(x, y)) {
                int p = board[y * 8 + x];
                if (p != 0) {
                    if (p == a || p == b) return true;
                    break;
                }
                x += d[0];
                y += d[1];
            }
        }
        return false;
    }

    public int kingSquare(boolean white) {
        int k = white ? KING : -KING;
        for (int i = 0; i < 64; i++) if (board[i] == k) return i;
        return -1;
    }

    public boolean inCheck() { return attacked(kingSquare(whiteToMove), !whiteToMove); }

    public List<Move> legalMoves() {
        List<Move> out = new ArrayList<Move>(48);
        for (Move m : pseudoMoves()) {
            Position n = make(m);
            if (!n.attacked(n.kingSquare(whiteToMove), !whiteToMove)) out.add(m);
        }
        return out;
    }

    private List<Move> pseudoMoves() {
        List<Move> out = new ArrayList<Move>(64);
        int side = whiteToMove ? 1 : -1;
        for (int sq = 0; sq < 64; sq++) {
            int p = board[sq] * side;
            if (p <= 0) continue;
            int f = sq % 8, r = sq / 8;
            if (p == PAWN) {
                int nr = r + side;
                if (board[nr * 8 + f] == 0) {
                    addPawn(out, sq, nr * 8 + f);
                    if (r == (whiteToMove ? 1 : 6) && board[(r + 2 * side) * 8 + f] == 0)
                        out.add(new Move(sq, (r + 2 * side) * 8 + f, 0));
                }
                for (int df = -1; df <= 1; df += 2) {
                    if (!on(f + df, nr)) continue;
                    int t = nr * 8 + f + df;
                    if (board[t] * side < 0 || t == ep) addPawn(out, sq, t);
                }
            } else if (p == KNIGHT || p == KING) {
                for (int[] d : p == KNIGHT ? KNIGHT_STEPS : KING_STEPS) {
                    if (!on(f + d[0], r + d[1])) continue;
                    int t = (r + d[1]) * 8 + f + d[0];
                    if (board[t] * side <= 0) out.add(new Move(sq, t, 0));
                }
                if (p == KING) addCastles(out, sq);
            } else {
                if (p == BISHOP || p == QUEEN) slide(out, sq, DIAGONAL, side);
                if (p == ROOK || p == QUEEN) slide(out, sq, STRAIGHT, side);
            }
        }
        return out;
    }

    private void addPawn(List<Move> out, int from, int to) {
        if (to / 8 == 0 || to / 8 == 7) {
            for (int t = QUEEN; t >= KNIGHT; t--) out.add(new Move(from, to, t));
        } else out.add(new Move(from, to, 0));
    }

    private void slide(List<Move> out, int sq, int[][] dirs, int side) {
        for (int[] d : dirs) {
            int x = sq % 8 + d[0], y = sq / 8 + d[1];
            while (on(x, y)) {
                int t = y * 8 + x;
                if (board[t] * side > 0) break;
                out.add(new Move(sq, t, 0));
                if (board[t] != 0) break;
                x += d[0];
                y += d[1];
            }
        }
    }

    private void addCastles(List<Move> out, int sq) {
        int home = whiteToMove ? 4 : 60;
        if (sq != home || attacked(home, !whiteToMove)) return;
        int rook = whiteToMove ? ROOK : -ROOK;
        int kingSide = whiteToMove ? 1 : 4, queenSide = whiteToMove ? 2 : 8;
        if ((castling & kingSide) != 0 && board[home + 3] == rook && board[home + 1] == 0 && board[home + 2] == 0
                && !attacked(home + 1, !whiteToMove))
            out.add(new Move(home, home + 2, 0));
        if ((castling & queenSide) != 0 && board[home - 4] == rook && board[home - 1] == 0 && board[home - 2] == 0
                && board[home - 3] == 0 && !attacked(home - 1, !whiteToMove))
            out.add(new Move(home, home - 2, 0));
    }

    public boolean isCapture(Move m) {
        return board[m.to] != 0 || (m.to == ep && Math.abs(board[m.from]) == PAWN);
    }

    public boolean isCastle(Move m) {
        return Math.abs(board[m.from]) == KING && Math.abs(m.to - m.from) == 2;
    }

    /** Returns the position after the move. The move must be at least pseudo-legal. */
    public Position make(Move m) {
        Position n = new Position();
        System.arraycopy(board, 0, n.board, 0, 64);
        int piece = board[m.from];
        int type = Math.abs(piece);
        int side = piece > 0 ? 1 : -1;
        n.halfmove = type == PAWN || isCapture(m) ? 0 : halfmove + 1;
        n.fullmove = fullmove + (whiteToMove ? 0 : 1);
        n.whiteToMove = !whiteToMove;
        if (type == PAWN && m.to == ep) n.board[m.to - 8 * side] = 0;
        n.board[m.to] = m.promo == 0 ? piece : side * m.promo;
        n.board[m.from] = 0;
        if (isCastle(m)) {
            int rookFrom = m.to > m.from ? m.from + 3 : m.from - 4;
            int rookTo = (m.from + m.to) / 2;
            n.board[rookTo] = n.board[rookFrom];
            n.board[rookFrom] = 0;
        }
        n.ep = type == PAWN && Math.abs(m.to - m.from) == 16 ? (m.from + m.to) / 2 : -1;
        n.castling = castling & rights(m.from) & rights(m.to);
        return n;
    }

    private static int rights(int sq) {
        switch (sq) {
            case 4: return ~3;
            case 60: return ~12;
            case 7: return ~1;
            case 0: return ~2;
            case 63: return ~4;
            case 56: return ~8;
            default: return ~0;
        }
    }

    public boolean insufficientMaterial() {
        int minors = 0;
        for (int p : board) {
            int t = Math.abs(p);
            if (t == PAWN || t == ROOK || t == QUEEN) return false;
            if (t == KNIGHT || t == BISHOP) minors++;
        }
        return minors <= 1;
    }
}
