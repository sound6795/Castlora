package com.castlora.app.chess;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Understands spoken chess. Instead of free speech recognition, what was heard is
 * compared with the legal moves in the current position.
 */
public final class VoiceParser {
    /** Which words count as file letters. */
    public static final int LETTERS_ANY = 0, LETTERS_CITIES = 1, LETTERS_NATO = 2, LETTERS_PLAIN = 3;
    private static Map<String, String> WORDS = build(LETTERS_ANY);
    private static int letterMode = LETTERS_ANY;

    public static synchronized void setLetterMode(int mode) {
        if (mode == letterMode) return;
        letterMode = mode;
        WORDS = build(mode);
    }

    /** The words the recogniser should lean towards for the chosen letter style. */
    public static List<String> letterHints() {
        List<String> out = new ArrayList<String>();
        for (Map.Entry<String, String> e : WORDS.entrySet())
            if (isFile(e.getValue()) && e.getKey().length() > 2) out.add(e.getKey());
        return out;
    }

    private static void words(Map<String, String> m, String value, String list) {
        for (String w : list.split(" ")) m.put(w, value);
    }

    private static Map<String, String> build(int mode) {
        Map<String, String> m = new HashMap<String, String>();
        words(m, "N", "knight knights night nights nite horse");
        words(m, "B", "bishop bishops");
        words(m, "R", "rook rooks brook rock ruk");
        words(m, "Q", "queen queens");
        words(m, "K", "king kings");
        words(m, "P", "pawn pawns pon porn paun");
        words(m, "1", "1 one won first");
        words(m, "2", "2 two too");
        words(m, "3", "3 three tree");
        words(m, "4", "4 four fore");
        words(m, "5", "5 five");
        words(m, "6", "6 six");
        words(m, "7", "7 seven");
        words(m, "8", "8 eight ate");
        words(m, "x", "x take takes capture captures cuts");
        // Plain letters and the ways recognisers commonly write them.
        words(m, "a", "a ay");
        words(m, "b", "b be bee");
        words(m, "c", "c see sea si");
        words(m, "d", "d dee");
        words(m, "e", "e ee");
        words(m, "f", "f ef eff");
        words(m, "g", "g gee ji jee");
        words(m, "h", "h aitch age each");
        if (mode == LETTERS_ANY || mode == LETTERS_CITIES) {
            words(m, "a", "apple apples");
            words(m, "b", "bombay mumbai");
            words(m, "c", "chennai madras");
            words(m, "d", "delhi deli");
            words(m, "e", "elephant");
            words(m, "f", "fox");
            words(m, "g", "gold");
            words(m, "h", "hotel");
        }
        if (mode == LETTERS_ANY || mode == LETTERS_NATO) {
            words(m, "a", "alpha alfa");
            words(m, "b", "bravo");
            words(m, "c", "charlie");
            words(m, "d", "delta");
            words(m, "e", "echo");
            words(m, "f", "foxtrot");
            words(m, "g", "golf");
            words(m, "h", "hotel");
        }
        return m;
    }

    private static final Pattern SQUARE_AFTER_PIECE = Pattern.compile("^([nbrqk])(x?)([a-h])([1-8])$");

    private VoiceParser() {}

    /** Turns heard words into chess tokens: N B R Q K P, files a-h, ranks 1-8, x. */
    static List<String> tokens(String heard) {
        String text = heard.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ")
                .replaceAll("\\b([a-z]{3,})([1-8])\\b", "$1 $2").trim(); // "chennai4" -> "chennai 4"
        List<String> raw = new ArrayList<String>();
        for (String w : text.split(" ")) {
            if (w.isEmpty()) continue;
            Matcher m = SQUARE_AFTER_PIECE.matcher(w);
            if (m.matches()) {
                raw.add(pieceWord(m.group(1)));
                if (!m.group(2).isEmpty()) raw.add("x");
                raw.add(m.group(3));
                raw.add(m.group(4));
            } else if (w.matches("([a-h][1-8])+")) {
                for (int i = 0; i < w.length(); i++) raw.add(w.substring(i, i + 1));
            } else if (w.equals("before")) {
                raw.add("b");
                raw.add("4");
            } else raw.add(w);
        }
        List<String> out = new ArrayList<String>();
        for (int i = 0; i < raw.size(); i++) {
            String w = raw.get(i);
            String last = out.isEmpty() ? "" : out.get(out.size() - 1);
            boolean afterFile = isFile(last);
            boolean nextIsFile = i + 1 < raw.size() && isFile(WORDS.get(raw.get(i + 1)));
            String t = WORDS.get(w);
            if (w.equals("to") || w.equals("for")) {
                // "e to" is e2, but "b to d1" uses "to" as an ordinary word.
                t = afterFile && !nextIsFile ? (w.equals("to") ? "2" : "4") : null;
            } else if (w.equals("the") && i + 1 < raw.size() && isRank(WORDS.get(raw.get(i + 1)))) {
                // "the four" is how d4 is often heard; elsewhere "the" is just a word.
                t = "d";
            } else if (w.equals("one") && !afterFile) {
                t = null; // "the one on f3"
            } else if ((w.equals("of") || w.equals("if")) && i + 1 < raw.size() && isRank(WORDS.get(raw.get(i + 1)))) {
                t = "f";
            }
            if (t != null) out.add(t);
        }
        return out;
    }

    private static String pieceWord(String letter) {
        return new String[] {"knight", "bishop", "rook", "queen", "king"}["nbrqk".indexOf(letter)];
    }

    private static boolean isFile(String t) { return t != null && t.length() == 1 && t.charAt(0) >= 'a' && t.charAt(0) <= 'h'; }

    private static boolean isRank(String t) { return t != null && t.length() == 1 && t.charAt(0) >= '1' && t.charAt(0) <= '8'; }

    /** The squares named in the phrase, in order. */
    public static List<Integer> squares(String heard) {
        List<String> t = tokens(heard);
        List<Integer> out = new ArrayList<Integer>();
        for (int i = 0; i + 1 < t.size(); i++) {
            if (isFile(t.get(i)) && isRank(t.get(i + 1))) {
                out.add(Position.square(t.get(i) + t.get(i + 1)));
                i++;
            }
        }
        return out;
    }

    /** The piece type named in the phrase, or 0. */
    public static int pieceNamed(String heard) {
        for (String t : tokens(heard)) {
            int i = "PNBRQK".indexOf(t);
            if (t.length() == 1 && i >= 0) return i + 1;
        }
        return 0;
    }

    /** All legal moves that fit the phrase. Empty: not understood. More than one: ask which. */
    public static List<Move> match(String heard, Position p, List<Move> legal) {
        String plain = " " + heard.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ").trim() + " ";
        List<Move> out = new ArrayList<Move>();
        if (plain.matches(".* (castle|castles|castling|castled|o o|0 0) .*")) {
            boolean queen = plain.matches(".* (long|queen|queenside|o o o|0 0 0) .*");
            boolean king = !queen && plain.matches(".* (short|king|kingside) .*");
            for (Move m : legal)
                if (p.isCastle(m) && (m.to > m.from ? !queen : !king)) out.add(m);
            return out;
        }
        if (plain.matches(".* (passant|passan|pass and|en pass|on pass|and pass|empassant|enpassant) .*")) {
            List<String> t = tokens(heard);
            int file = -1;
            for (String s : t) if (isFile(s)) { file = s.charAt(0) - 'a'; break; }
            for (Move m : legal)
                if (p.isEnPassant(m) && (file < 0 || m.from % 8 == file || m.to % 8 == file)) out.add(m);
            return out;
        }
        List<String> t = tokens(heard);
        int piece = 0, promo = 0, fromFile = -1, fromRank = -1;
        boolean capture = false;
        List<Integer> squares = new ArrayList<Integer>();
        List<String> loose = new ArrayList<String>();
        for (int i = 0; i < t.size(); i++) {
            String s = t.get(i);
            if (isFile(s) && i + 1 < t.size() && isRank(t.get(i + 1))) {
                squares.add(Position.square(s + t.get(i + 1)));
                i++;
            } else if (s.equals("x")) capture = true;
            else if ("PNBRQK".contains(s)) {
                int type = "PNBRQK".indexOf(s) + 1;
                // A piece named after the destination is a promotion choice.
                if (!squares.isEmpty() && type >= Position.KNIGHT && type <= Position.QUEEN) promo = type;
                else if (piece == 0) piece = type;
            } else loose.add(s);
        }
        if (squares.isEmpty()) return out;
        int to = squares.get(squares.size() - 1);
        for (String s : loose) {
            if (isFile(s)) fromFile = s.charAt(0) - 'a';
            else if (isRank(s)) fromRank = s.charAt(0) - '1';
        }
        int from = squares.size() > 1 ? squares.get(squares.size() - 2) : -1;
        collect(out, p, legal, to, from, piece, fromFile, fromRank, capture, promo);
        // "e takes d5", naming the pawn that is taken en passant.
        if (out.isEmpty() && to == p.enPassantVictim())
            collect(out, p, legal, p.ep, from, piece, fromFile, fromRank, capture, promo);
        // "e4" on its own means the pawn move, as in written chess notation.
        if (piece == 0 && from < 0 && out.size() > 1) {
            List<Move> pawns = new ArrayList<Move>();
            for (Move m : out) if (Math.abs(p.board[m.from]) == Position.PAWN) pawns.add(m);
            if (!pawns.isEmpty()) return pawns;
        }
        return out;
    }

    private static void collect(List<Move> out, Position p, List<Move> legal, int to, int from, int piece,
                                int fromFile, int fromRank, boolean capture, int promo) {
        for (Move m : legal) {
            int type = Math.abs(p.board[m.from]);
            if (m.to != to) continue;
            if (from >= 0 && m.from != from) continue;
            if (piece != 0 && type != piece) continue;
            if (fromFile >= 0 && m.from % 8 != fromFile) continue;
            if (fromRank >= 0 && m.from / 8 != fromRank) continue;
            if (capture && !p.isCapture(m)) continue;
            if (promo != 0 && m.promo != promo) continue;
            out.add(m);
        }
    }

    /** Narrows an "which one?" question with an answer such as "from b1", "f" or "queen". */
    public static List<Move> narrow(List<String> guesses, Position p, List<Move> candidates) {
        for (String g : guesses) {
            List<String> t = tokens(g);
            List<Integer> squares = squares(g);
            int piece = pieceNamed(g);
            List<Move> out = new ArrayList<Move>();
            for (Move m : candidates) {
                if (!squares.isEmpty()) {
                    if (squares.get(squares.size() - 1) == m.from) out.add(m);
                } else if (m.promo != 0 && piece == m.promo) out.add(m);
                else if (m.promo == 0 && t.contains(Position.name(m.from).substring(0, 1))) out.add(m);
                else if (m.promo == 0 && t.contains(Position.name(m.from).substring(1))) out.add(m);
            }
            if (out.size() == 1) return out;
        }
        return new ArrayList<Move>();
    }

    /** Tries each of the recogniser's guesses, preferring one that names exactly one move. */
    public static List<Move> best(List<String> guesses, Position p, List<Move> legal) {
        List<Move> several = new ArrayList<Move>();
        for (String g : guesses) {
            List<Move> m = match(g, p, legal);
            if (m.size() == 1) return m;
            if (several.isEmpty()) several = m;
        }
        return several;
    }
}
