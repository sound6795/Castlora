import com.castlora.app.chess.*;
import java.util.*;

public class CoreTest {
    static int failures = 0;

    static long perft(Position p, int d) {
        if (d == 0) return 1;
        long n = 0;
        for (Move m : p.legalMoves()) n += d == 1 ? 1 : perft(p.make(m), d - 1);
        return n;
    }

    static void check(String name, Object want, Object got) {
        if (!want.equals(got)) { failures++; System.out.println("FAIL " + name + ": want " + want + " got " + got); }
    }

    static String voice(String fen, String heard) {
        Position p = Position.fromFen(fen);
        List<String> out = new ArrayList<String>();
        for (Move m : VoiceParser.match(heard, p, p.legalMoves())) out.add(m.uci());
        Collections.sort(out);
        return String.join(" ", out);
    }

    public static void main(String[] args) {
        String[][] perfts = {
            {Position.START, "5", "4865609"},
            {"r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1", "4", "4085603"},
            {"8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - - 0 1", "5", "674624"},
            {"r3k2r/Pppp1ppp/1b3nbN/nP6/BBP1P3/q4N2/Pp1P2PP/R2Q1RK1 w kq - 0 1", "4", "422333"},
            {"rnbq1k1r/pp1Pbppp/2p5/8/2B5/8/PPP1NnPP/RNBQK2R w KQ - 1 8", "4", "2103487"}};
        for (String[] t : perfts)
            check("perft " + t[0], Long.parseLong(t[2]), perft(Position.fromFen(t[0]), Integer.parseInt(t[1])));

        String s = Position.START;
        for (String h : new String[] {"knight f3", "Knight F3", "night f3", "knight f 3", "night F three", "Nf3", "knight to f3",
                "horse f three", "knight if 3", "knight of three", "g1 f3", "g one to f three", "golf 1 foxtrot 3"})
            check(h, "g1f3", voice(s, h));
        for (String h : new String[] {"e4", "e 4", "e for", "e four", "pawn to e4", "pawn e for", "e2 e4", "e two to e four", "e to e four", "echo 4"})
            check(h, "e2e4", voice(s, h));
        check("be 3", "b2b3", voice(s, "be 3"));
        check("before", "b2b4", voice(s, "before"));
        check("the article", "g1f3", voice(s, "move the knight to f3"));
        check("the four", "d2d4", voice(s, "the four"));
        check("see four", "c2c4", voice(s, "see four"));
        check("illegal", "", voice(s, "knight e4"));
        check("noise", "", voice(s, "hello there"));
        String two = "4k3/8/8/8/8/5N2/8/1N2K3 w - - 0 1";
        check("ambiguous", "b1d2 f3d2", voice(two, "knight d2"));
        check("file hint", "b1d2", voice(two, "knight b d2"));
        check("from square", "f3d2", voice(two, "knight f3 to d2"));
        check("b to d2", "b1d2", voice(two, "knight b to d2"));
        String castle = "r3k2r/8/8/8/8/8/8/R3K2R w KQkq - 0 1";
        check("castle short", "e1g1", voice(castle, "castle short"));
        check("castle long", "e1c1", voice(castle, "castles queen side"));
        check("castle king side", "e1g1", voice(castle, "castle king side"));
        check("castle", "e1c1 e1g1", voice(castle, "castle"));
        String promo = "8/P6k/8/8/8/8/7K/8 w - - 0 1";
        check("promote queen", "a7a8q", voice(promo, "a8 queen"));
        check("promote knight", "a7a8n", voice(promo, "a8 promote to knight"));
        check("promote unsaid", "a7a8b a7a8n a7a8q a7a8r", voice(promo, "a 8"));
        String take = "4k3/8/8/3p4/4P3/8/8/4K3 w - - 0 1";
        check("takes", "e4d5", voice(take, "e takes d5"));
        check("pawn takes", "e4d5", voice(take, "pawn takes d5"));
        String bishop = "4k3/8/8/8/2p5/1B6/1P6/4K3 w - - 0 1";
        check("bishop takes", "b3c4", voice(bishop, "bishop takes c4"));
        check("bc4", "b3c4", voice(bishop, "bishop c4"));
        check("rook word", "a1a5", voice(castle, "brook a5"));

        Position tp = Position.fromFen(two);
        List<Move> c = VoiceParser.match("knight d2", tp, tp.legalMoves());
        for (String[] a : new String[][] {{"from b1", "b1d2"}, {"b", "b1d2"}, {"the one on f3", "f3d2"}, {"knight f3", "f3d2"}, {"b one", "b1d2"}})
            check("narrow " + a[0], "[" + a[1] + "]", VoiceParser.narrow(Arrays.asList(a[0]), tp, c).toString());
        check("narrow new move", "[]", VoiceParser.narrow(Arrays.asList("knight c3"), tp, c).toString());
        Position pp = Position.fromFen(promo);
        check("narrow promo", "[a7a8r]", VoiceParser.narrow(Arrays.asList("rook"), pp, VoiceParser.match("a8", pp, pp.legalMoves())).toString());
        // Indian city and NATO words, and words glued to numbers.
        for (String h : new String[] {"knight fox 3", "knight fox three", "knight foxtrot 3", "night fox3", "Knight fox for"})
            check(h, h.endsWith("for") ? "" : "g1f3", voice(s, h));
        String open = "rnbqkbnr/pppp1ppp/8/4p3/4P3/8/PPPP1PPP/RNBQKBNR w KQkq - 0 2";
        for (String h : new String[] {"bishop chennai 4", "bishop chennai4", "Bishop Chennai four", "bishop charlie 4", "bishop c4"})
            check(h, "f1c4", voice(open, h));
        check("delhi 4", "d2d4", voice(s, "delhi 4"));
        check("apple 3", "a2a3", voice(s, "apple 3"));
        check("bombay 4", "b2b4", voice(s, "bombay 4"));
        check("elephant 4", "e2e4", voice(s, "elephant 4"));
        check("gold 3", "g2g3", voice(s, "gold 3"));
        check("hotel 4", "h2h4", voice(s, "hotel 4"));
        VoiceParser.setLetterMode(VoiceParser.LETTERS_NATO);
        check("nato mode ignores cities", "", voice(s, "chennai 4"));
        check("nato mode", "c2c4", voice(s, "charlie 4"));
        VoiceParser.setLetterMode(VoiceParser.LETTERS_CITIES);
        check("city mode", "c2c4", voice(s, "chennai 4"));
        VoiceParser.setLetterMode(VoiceParser.LETTERS_ANY);

        // En passant: white pawn e5, black just played d7-d5.
        String ep = "rnbqkbnr/ppp1p1pp/8/3pPp2/8/8/PPPP1PPP/RNBQKBNR w KQkq d6 0 3";
        check("ep square", "e5d6", voice(ep, "e takes d6"));
        check("ep victim square", "e5d6", voice(ep, "e takes d5"));
        check("ep words", "e5d6", voice(ep, "takes en passant"));
        check("ep words 2", "e5d6", voice(ep, "pawn takes on passant"));
        Position epp = Position.fromFen(ep);
        check("ep speech", "Pawn takes d6 en passant", Speak.move(epp, epp.parse("e5d6")));
        check("ep victim", "d5", Position.name(epp.enPassantVictim()));
        check("ep made", "rnbqkbnr/ppp1p1pp/3P4/5p2/8/8/PPPP1PPP/RNBQKBNR b KQkq - 0 3", epp.make(epp.parse("e5d6")).fen());

        check("review book", 'B', Review.tag(30, 20, false, true));
        check("review best", 'S', Review.tag(30, 30, true, false));
        check("review blunder", 'X', Review.tag(300, -400, false, false));
        check("review mistake", 'M', Review.tag(100, -60, false, false));
        check("summary", "White: 1 blunder. Black: 2 mistakes.", Review.summary("SMXMB", true));

        Game g = Game.fromUci(Position.START, "f2f3 e7e5 g2g4 d8h4");
        check("fools mate", "Black wins by checkmate.", g.result());
        g = Game.fromUci(Position.START, "g1f3 g8f6 f3g1 f6g8 g1f3 g8f6 f3g1 f6g8");
        check("repetition", "Draw by threefold repetition.", g.result());
        check("army", "White: king e1; queen d1; rooks a1, h1; bishops c1, f1; knights b1, g1; pawns a2, b2, c2, d2, e2, f2, g2, h2.",
                Speak.army(Position.fromFen(Position.START), true));

        Engine engine = new Engine();
        for (int level = 1; level <= 8; level++) {
            Game e = new Game();
            for (int i = 0; i < 6 && e.result() == null; i++)
                check("engine legal " + level, true, e.play(engine.choose(e.position(), level)));
        }
        check("mate in 1", "a1a8", engine.choose(Position.fromFen("6k1/5ppp/8/8/8/8/5PPP/R5K1 w - - 0 1"), 7).uci());
        check("takes queen", "d1d8", engine.choose(Position.fromFen("3q2k1/5ppp/8/8/8/8/5PPP/3R2K1 w - - 0 1"), 5).uci());
        System.out.println(failures == 0 ? "ALL TESTS PASSED" : failures + " FAILURES");
        if (failures > 0) System.exit(1);
    }
}
