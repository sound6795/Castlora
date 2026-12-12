import com.sun.net.httpserver.*;
import com.castlora.app.online.*;
import java.io.*;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

/** Runs the Lichess client against a local server that answers like the Lichess API documentation. */
public class LichessTest {
    static int bad = 0;
    static void check(String name, Object want, Object got) {
        if (!String.valueOf(want).equals(String.valueOf(got))) { bad++; System.out.println("FAIL " + name + ": want " + want + " got " + got); }
    }
    static final BlockingQueue<String> gameLines = new LinkedBlockingQueue<>();
    static volatile String lastForm = "", lastAuth = "";
    static volatile boolean seekClosed;

    static String body(HttpExchange x) throws IOException {
        return new String(x.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
    }
    static void send(HttpExchange x, int code, String json) throws IOException {
        byte[] b = json.getBytes(StandardCharsets.UTF_8);
        x.getResponseHeaders().set("Content-Type", "application/json");
        x.sendResponseHeaders(code, b.length);
        x.getResponseBody().write(b);
        x.close();
    }

    public static void main(String[] a) throws Exception {
        HttpServer s = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        s.setExecutor(Executors.newCachedThreadPool());
        s.createContext("/api/token", x -> { lastForm = body(x); send(x, 200, "{\"token_type\":\"Bearer\",\"access_token\":\"lio_test\",\"expires_in\":31536000}"); });
        s.createContext("/api/account", x -> { lastAuth = x.getRequestHeaders().getFirst("Authorization");
            send(x, "Bearer lio_test".equals(lastAuth) ? 200 : 401, "Bearer lio_test".equals(lastAuth) ? "{\"id\":\"kenneth\",\"username\":\"Kenneth\"}" : "{\"error\":\"No such token\"}"); });
        s.createContext("/api/stream/event", x -> {
            x.sendResponseHeaders(200, 0);
            OutputStream o = x.getResponseBody();
            try {
                o.write(("{\"type\":\"challenge\",\"challenge\":{\"id\":\"cMB4MrbB\",\"challenger\":{\"name\":\"Adriana\",\"id\":\"adriana\",\"rating\":737},"
                        + "\"timeControl\":{\"type\":\"clock\",\"limit\":300,\"increment\":3,\"show\":\"5+3\"},\"rated\":false,\"variant\":{\"key\":\"standard\"}}}\n\n").getBytes());
                o.flush();
                o.write("{\"type\":\"gameStart\",\"game\":{\"gameId\":\"umaa1cYl\",\"color\":\"white\",\"opponent\":{\"username\":\"Salma\",\"rating\":752},\"isMyTurn\":true}}\n".getBytes());
                o.flush();
                for (int i = 0; i < 100; i++) { Thread.sleep(100); o.write("\n".getBytes()); o.flush(); }
            } catch (Exception closed) { /* client went away */ }
            x.close();
        });
        s.createContext("/api/challenge/", x -> {
            String p = x.getRequestURI().getPath(); lastForm = body(x);
            if (p.endsWith("/accept") || p.endsWith("/decline") || p.endsWith("/cancel")) send(x, 200, "{\"ok\":true}");
            else if (p.endsWith("/nobody")) send(x, 404, "{\"error\":\"Not found\"}");
            else send(x, 200, "{\"id\":\"RkKmi9nN\",\"url\":\"https://lichess.org/game/RkKmi9nN\",\"status\":\"created\",\"destUser\":{\"name\":\"Salma\",\"id\":\"salma\"}}");
        });
        s.createContext("/api/board/seek", x -> {
            lastForm = body(x);
            x.sendResponseHeaders(200, 0);
            OutputStream o = x.getResponseBody();
            try { for (int i = 0; i < 200; i++) { Thread.sleep(50); o.write("\n".getBytes()); o.flush(); } }
            catch (Exception closed) { seekClosed = true; }
            x.close();
        });
        s.createContext("/api/board/game/stream/", x -> {
            x.sendResponseHeaders(200, 0);
            OutputStream o = x.getResponseBody();
            try {
                o.write(("{\"id\":\"umaa1cYl\",\"white\":{\"id\":\"kenneth\",\"name\":\"Kenneth\",\"rating\":716},\"black\":{\"id\":\"salma\",\"name\":\"Salma\",\"rating\":752},"
                        + "\"initialFen\":\"startpos\",\"clock\":{\"initial\":300000,\"increment\":0},\"type\":\"gameFull\","
                        + "\"state\":{\"type\":\"gameState\",\"moves\":\"\",\"wtime\":300000,\"btime\":300000,\"winc\":0,\"binc\":0,\"status\":\"started\"}}\n").getBytes());
                o.flush();
                while (true) {
                    String l = gameLines.poll(5, TimeUnit.SECONDS);
                    if (l == null || l.equals("END")) break;
                    o.write((l + "\n").getBytes()); o.flush();
                }
            } catch (Exception closed) { }
            x.close();
        });
        s.createContext("/api/board/game/", x -> {
            String p = x.getRequestURI().getPath(); body(x);
            if (p.endsWith("/move/e2e5")) send(x, 400, "{\"error\":\"Piece on e2 cannot move to e5\"}");
            else send(x, 200, "{\"ok\":true}");
        });
        s.start();
        String base = "http://127.0.0.1:" + s.getAddress().getPort();

        // Sign-in
        String v = Lichess.randomString();
        check("verifier length", true, v.length() >= 43);
        check("RFC 7636 example", "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM", Lichess.codeChallenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"));
        String url = Lichess.authorizeUrl(base, v, "st4te");
        check("authorize url", true, url.contains("/oauth?response_type=code&client_id=com.castlora.app")
                && url.contains("redirect_uri=com.castlora.app%3A%2F%2Flichess-login") && url.contains("scope=board%3Aplay+challenge%3Aread+challenge%3Awrite")
                && url.contains("code_challenge_method=S256") && url.contains("state=st4te"));
        String token = Lichess.exchange(base, "liu_code", v);
        check("token", "lio_test", token);
        check("token form", true, lastForm.contains("grant_type=authorization_code") && lastForm.contains("code=liu_code") && lastForm.contains("code_verifier=" + v));
        Lichess li = new Lichess(base, token);
        check("account", "Kenneth", Json.text(li.account(), "username"));
        try { new Lichess(base, "wrong").account(); bad++; } catch (Lichess.Refused r) { check("refused 401", 401, r.status); check("error text", "No such token", r.getMessage()); }

        // Event stream
        List<Map<String, Object>> events = new ArrayList<>();
        Lichess.Handle h = new Lichess.Handle();
        Thread t = new Thread(() -> { try { li.events(m -> { synchronized (events) { events.add(m); } }, h); } catch (IOException e) { System.out.println("event error " + e); } });
        t.start(); Thread.sleep(600); h.close(); t.join(3000);
        check("events closed", false, t.isAlive());
        check("event count", 2, events.size());
        Map<String, Object> ch = Json.map(events.get(0), "challenge");
        check("challenger", "Adriana", Json.text(Json.map(ch, "challenger"), "name"));
        check("time control", "Blitz, 5 minutes plus 3 seconds", OnlineGame.timeControl(Json.map(ch, "timeControl")));
        check("game start", "umaa1cYl", Json.text(Json.map(events.get(1), "game"), "gameId"));

        // Challenges
        Map<String, Object> c = li.challenge("Salma", 300, 3, 0, false, "random");
        check("challenge id", "RkKmi9nN", Json.text(c, "id"));
        check("challenge form", "rated=false&color=random&variant=standard&clock.limit=300&clock.increment=3", lastForm);
        li.challenge("Salma", 0, 0, 3, true, "white");
        check("correspondence form", "rated=true&color=white&variant=standard&days=3", lastForm);
        try { li.challenge("nobody", 300, 0, 0, false, "random"); bad++; } catch (Lichess.Refused r) { check("unknown user", "Not found", r.getMessage()); }
        li.accept("cMB4MrbB"); li.decline("cMB4MrbB"); li.cancel("RkKmi9nN");

        // Seek: blocks until cancelled
        Lichess.Handle sh = new Lichess.Handle();
        Thread st = new Thread(() -> { try { li.seek(10, 0, 0, false, sh); } catch (IOException e) { System.out.println("seek error " + e); } });
        st.start(); Thread.sleep(400);
        check("seek running", true, st.isAlive());
        check("seek form", "rated=false&variant=standard&time=10&increment=0", lastForm);
        sh.close(); st.join(3000);
        check("seek cancelled", false, st.isAlive());

        // Game stream and moves
        List<Map<String, Object>> lines = new ArrayList<>();
        Lichess.Handle gh = new Lichess.Handle();
        Thread gt = new Thread(() -> { try { li.game("umaa1cYl", m -> { synchronized (lines) { lines.add(m); } }, gh); } catch (IOException e) { System.out.println("game error " + e); } });
        gt.start(); Thread.sleep(300);
        li.move("umaa1cYl", "e2e4");
        gameLines.add("{\"type\":\"gameState\",\"moves\":\"e2e4\",\"wtime\":298000,\"btime\":300000,\"winc\":0,\"binc\":0,\"status\":\"started\"}");
        gameLines.add("{\"type\":\"gameState\",\"moves\":\"e2e4 e7e5\",\"wtime\":298000,\"btime\":295000,\"winc\":0,\"binc\":0,\"status\":\"started\",\"bdraw\":true}");
        gameLines.add("{\"type\":\"opponentGone\",\"gone\":true,\"claimWinInSeconds\":50}");
        gameLines.add("{\"type\":\"gameState\",\"moves\":\"e2e4 e7e5\",\"wtime\":298000,\"btime\":295000,\"winc\":0,\"binc\":0,\"status\":\"resign\",\"winner\":\"white\"}");
        gameLines.add("END");
        gt.join(5000);
        check("game lines", 5, lines.size());
        check("game full", "gameFull", Json.text(lines.get(0), "type"));
        check("black name", "Salma", Json.text(Json.map(lines.get(0), "black"), "name"));
        check("draw offer", true, Json.flag(lines.get(2), "bdraw"));
        Map<String, Object> last = lines.get(4);
        check("finished", true, OnlineGame.finished(Json.text(last, "status")));
        check("result", "White wins. Black resigned.", OnlineGame.result(Json.text(last, "status"), Json.text(last, "winner"), "Kenneth", "Salma"));
        try { li.move("umaa1cYl", "e2e5"); bad++; } catch (Lichess.Refused r) { check("bad move", "Piece on e2 cannot move to e5", r.getMessage()); }

        // Sync and clocks
        check("append", "[e7e5]", OnlineGame.newMoves(OnlineGame.split("e2e4"), OnlineGame.split("e2e4 e7e5")));
        check("same", "[]", OnlineGame.newMoves(OnlineGame.split("e2e4"), OnlineGame.split("e2e4")));
        check("takeback", null, OnlineGame.newMoves(OnlineGame.split("e2e4 e7e5"), OnlineGame.split("e2e4")));
        check("diverged", null, OnlineGame.newMoves(OnlineGame.split("e2e4"), OnlineGame.split("d2d4 d7d5")));
        check("empty", "[]", OnlineGame.split(""));
        check("spoken", "4 minutes 5 seconds", OnlineGame.spokenTime(245000));
        check("spoken min", "1 minute", OnlineGame.spokenTime(60000));
        check("shown", "4:05", OnlineGame.shownTime(244100));
        check("rapid", "Rapid", OnlineGame.speed(600, 0));
        check("blitz", "Blitz", OnlineGame.speed(300, 3));
        check("timeout result", "Black wins on time.", OnlineGame.result("outoftime", "black", "", ""));
        Map<String, Object> acct = Json.object("{\"id\":\"bobby\",\"perfs\":{\"bullet\":{\"games\":0,\"rating\":1500,\"prov\":true},"
                + "\"blitz\":{\"games\":503,\"rating\":1795},\"rapid\":{\"games\":1,\"rating\":1500,\"prov\":true},\"puzzle\":{\"games\":200,\"rating\":1656}},"
                + "\"count\":{\"all\":7065,\"draw\":961,\"loss\":3073,\"win\":3031,\"playing\":2}}");
        check("account stats", "[Games played: 7065, Won: 3031, Lost: 3073, Drawn: 961, Games in progress: 2, Blitz rating: 1795, 503 games, "
                + "Rapid rating: 1500, provisional, 1 game, Puzzle rating: 1656, 200 puzzles]", OnlineGame.accountStats(acct));
        check("json unicode", "é\n", Json.text(Json.object("{\"a\":\"\\u00e9\\n\"}"), "a"));
        s.stop(0);
        System.out.println(bad == 0 ? "LICHESS TESTS PASSED" : bad + " FAILURES");
        System.exit(bad == 0 ? 0 : 1);
    }
}
