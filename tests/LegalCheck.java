import com.castlora.app.chess.*;
import java.nio.file.*;
import java.util.*;
public class LegalCheck {
    public static void main(String[] a) throws Exception {
        int bad = 0, n = 0;
        for (String line : Files.readAllLines(Paths.get(a[0]))) {
            String[] p = line.split("\\|"); n++;
            List<String> got = new ArrayList<>();
            for (Move m : Position.fromFen(p[0]).legalMoves()) got.add(m.uci());
            Collections.sort(got);
            if (!String.join(" ", got).equals(p[1])) { if (bad++ < 5) System.out.println("DIFF " + p[0] + "\n want " + p[1] + "\n got  " + String.join(" ", got)); }
        }
        System.out.println(n + " positions, " + bad + " differences");
    }
}
