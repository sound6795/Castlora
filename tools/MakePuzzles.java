import com.castlora.app.chess.*;
import java.util.*;

/** Generates checkmate puzzles with exactly one key move, proven by exhaustive search. */
public class MakePuzzles {
    static String fen(Position p) {
        StringBuilder s = new StringBuilder();
        for (int r = 7; r >= 0; r--) {
            int gap = 0;
            for (int f = 0; f < 8; f++) {
                int x = p.board[r * 8 + f];
                if (x == 0) { gap++; continue; }
                if (gap > 0) s.append(gap);
                gap = 0;
                char c = "pnbrqk".charAt(Math.abs(x) - 1);
                s.append(x > 0 ? Character.toUpperCase(c) : c);
            }
            if (gap > 0) s.append(gap);
            if (r > 0) s.append('/');
        }
        s.append(p.whiteToMove ? " w " : " b ");
        String c = "";
        if ((p.castling & 1) != 0) c += "K";
        if ((p.castling & 2) != 0) c += "Q";
        if ((p.castling & 4) != 0) c += "k";
        if ((p.castling & 8) != 0) c += "q";
        s.append(c.isEmpty() ? "-" : c).append(' ').append(p.ep < 0 ? "-" : Position.name(p.ep));
        return s.append(" 0 1").toString();
    }

    public static void main(String[] args) {
        Random random = new Random(7);
        Engine engine = new Engine();
        List<String> one = new ArrayList<String>(), two = new ArrayList<String>();
        Set<String> seen = new HashSet<String>();
        for (int game = 0; game < 20000 && (one.size() < 20 || two.size() < 20); game++) {
            Position p = Position.fromFen(Position.START);
            int taken1 = 0, taken2 = 0;
            for (int ply = 0; ply < 140; ply++) {
                List<Move> legal = p.legalMoves();
                if (legal.isEmpty() || p.insufficientMaterial()) break;
                if (ply > 24 && seen.add(p.key())) {
                    List<Move> m1 = Engine.mates(p, 1);
                    if (m1.size() == 1 && one.size() < 20 && taken1 == 0) { one.add(fen(p)); taken1++; }
                    else if (m1.isEmpty() && two.size() < 20 && taken2 == 0 && random.nextInt(3) == 0) {
                        if (engine.search(p, 4, 2000, 0).score >= Engine.MATE - 10 && Engine.mates(p, 2).size() == 1) {
                            two.add(fen(p));
                            taken2++;
                        }
                    }
                }
                Move m = random.nextInt(10) < 4 ? legal.get(random.nextInt(legal.size())) : engine.search(p, 1, 200, 60).move;
                p = p.make(m);
            }
        }
        StringBuilder s = new StringBuilder("package com.castlora.app.chess;\n\n"
                + "/** Checkmate puzzles generated and proven by tools/MakePuzzles.java. */\n"
                + "public final class Puzzles {\n    private Puzzles() {}\n");
        for (int n = 1; n <= 2; n++) {
            s.append("\n    public static final String[] MATE_IN_").append(n).append(" = {\n");
            for (String f : n == 1 ? one : two) s.append("        \"").append(f).append("\",\n");
            s.append("    };\n");
        }
        System.out.print(s.append("}\n"));
        System.err.println(one.size() + " mate in one, " + two.size() + " mate in two");
    }
}
