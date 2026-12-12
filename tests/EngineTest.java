import com.castlora.app.chess.*;
import java.io.File;
import java.nio.file.*;
import java.util.*;

/** Drives a real Stockfish through UciEngine, and checks the opening book and puzzle file. */
public class EngineTest {
    public static void main(String[] a) throws Exception {
        int bad = 0;
        UciEngine e = new UciEngine(Arrays.asList(a[0]), null);
        e.option("EvalFile", a[1]);
        e.ready();
        System.out.println("engine: " + e.name());
        Position p = Position.fromFen("6k1/5ppp/8/8/8/8/5PPP/R5K1 w - - 0 1");
        UciEngine.Result r = e.search(p.fen(), "depth 12", 2, 20);
        System.out.println("mate in 1: best " + r.best + " lines " + r.lines.size() + " mate " + r.lines.get(0).mate);
        if (!"a1a8".equals(r.best) || r.lines.get(0).mate != 1 || r.lines.size() != 2) bad++;
        Position mated = Position.fromFen("R5k1/5ppp/8/8/8/8/5PPP/6K1 b - - 1 1");
        r = e.search(mated.fen(), "depth 5", 1, 20);
        System.out.println("mated: best " + r.best + " value " + (r.lines.isEmpty() ? "none" : r.lines.get(0).value()));
        if (r.best != null) bad++;
        r = e.search(Position.fromFen(Position.START).fen(), "depth 8", 1, 0);
        System.out.println("skill 0 move: " + r.best);
        if (Position.fromFen(Position.START).parse(r.best) == null) bad++;

        Book book = new Book(new String(Files.readAllBytes(Paths.get(a[2])), "UTF-8"));
        Game g = Game.fromUci(Position.START, "e2e4 c7c5 g1f3");
        System.out.println("book size " + book.size() + ", after 1.e4 c5 2.Nf3: '" + book.name(g.position()) + "' in book " + book.contains(g.position()));
        if (!book.contains(g.position()) || !book.contains(g.positionAt(1))) bad++;
        if (book.contains(Game.fromUci(Position.START, "a2a3 h7h5 h2h4 a7a5 b1a3").position())) bad++;

        List<Puzzle> puzzles = Puzzle.parse(new String(Files.readAllBytes(Paths.get(a[3])), "UTF-8"));
        Map<String, Integer> per = new TreeMap<>();
        for (Puzzle z : puzzles) {
            per.merge(z.category, 1, Integer::sum);
            Game pg = new Game(z.fen);
            for (String m : z.moves) {
                Move mv = pg.position().parse(m);
                if (mv == null || !pg.play(mv)) { bad++; System.out.println("illegal puzzle move " + z.fen + " " + m); break; }
            }
            if (z.moves.length % 2 != 1) { bad++; System.out.println("puzzle ends on opponent move " + z.fen); }
            if (z.isMate() && !(pg.position().legalMoves().isEmpty() && pg.position().inCheck())) { bad++; System.out.println("mate puzzle without mate " + z.fen); }
            if (z.isMate() && z.moves.length != 2 * Integer.parseInt(z.category.substring(4)) - 1) { bad++; System.out.println("wrong length " + z.fen); }
        }
        System.out.println("puzzles " + per);
        e.quit();
        System.out.println(bad == 0 ? "ENGINE TESTS PASSED" : bad + " FAILURES");
        if (bad > 0) System.exit(1);
    }
}
