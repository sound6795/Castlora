import com.sun.net.httpserver.*;
import com.castlora.app.online.*;
import java.io.*;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

/** Two players use a room on a local server that behaves like the Firebase Realtime Database REST API. */
public class RoomTest {
    static int bad = 0;
    static void check(String name, Object want, Object got) {
        if (!String.valueOf(want).equals(String.valueOf(got))) { bad++; System.out.println("FAIL " + name + ": want " + want + " got " + got); }
    }
    static final Map<String, Object> db = new LinkedHashMap<>();
    static final List<Object[]> listeners = new CopyOnWriteArrayList<>(); // {path, queue}

    @SuppressWarnings("unchecked")
    static Object stamp(Object v) {
        if (v instanceof Map) {
            Map<String, Object> m = (Map<String, Object>) v;
            if ("timestamp".equals(m.get(".sv"))) return System.currentTimeMillis();
            Map<String, Object> out = new LinkedHashMap<>();
            for (Map.Entry<String, Object> e : m.entrySet()) out.put(e.getKey(), stamp(e.getValue()));
            return out;
        }
        return v;
    }
    @SuppressWarnings("unchecked")
    static Map<String, Object> node(String path, boolean create) {
        Map<String, Object> n = db;
        for (String p : path.split("/")) {
            if (p.isEmpty()) continue;
            Object next = n.get(p);
            if (!(next instanceof Map)) { if (!create) return null; next = new LinkedHashMap<String, Object>(); n.put(p, next); }
            n = (Map<String, Object>) next;
        }
        return n;
    }
    static Object getAt(String path) {
        String[] parts = path.replaceAll("^/|/$", "").split("/");
        Map<String, Object> parent = node(String.join("/", Arrays.copyOf(parts, parts.length - 1)), false);
        return parent == null ? null : parent.get(parts[parts.length - 1]);
    }
    static void notify(String path, String event, Object data) {
        for (Object[] l : listeners) {
            String lp = (String) l[0];
            if (path.startsWith(lp)) {
                String rel = path.substring(lp.length());
                ((BlockingQueue<String>) l[1]).add("event: " + event + "\ndata: " + Json.write(Map.of("path", rel.isEmpty() ? "/" : rel, "data", data == null ? "null" : data)).replace("\"data\":\"null\"", "\"data\":null") + "\n\n");
            }
        }
    }

    public static void main(String[] a) throws Exception {
        HttpServer s = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        s.setExecutor(Executors.newCachedThreadPool());
        s.createContext("/", x -> {
            String path = x.getRequestURI().getPath().replaceAll("\\.json$", "");
            String q = x.getRequestURI().getQuery();
            String method = x.getRequestMethod();
            if ("POST".equals(method) && q != null && q.contains("x-http-method-override=PATCH")) method = "PATCH";
            String body = new String(x.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            String accept = x.getRequestHeaders().getFirst("Accept");
            if ("GET".equals(method) && "text/event-stream".equals(accept)) {
                BlockingQueue<String> queue = new LinkedBlockingQueue<>();
                Object[] l = {path, queue};
                Object cur;
                synchronized (db) { cur = getAt(path); listeners.add(l); }
                x.getResponseHeaders().set("Content-Type", "text/event-stream");
                x.sendResponseHeaders(200, 0);
                OutputStream o = x.getResponseBody();
                try {
                    o.write(("event: put\ndata: " + Json.write(new LinkedHashMap<>(Map.of("path", "/"))).replace("}", ",\"data\":" + Json.write(cur) + "}") + "\n\n").getBytes());
                    o.flush();
                    while (true) {
                        String ev = queue.poll(1, TimeUnit.SECONDS);
                        o.write((ev == null ? "event: keep-alive\ndata: null\n\n" : ev).getBytes()); o.flush();
                    }
                } catch (Exception gone) { listeners.remove(l); }
                x.close();
                return;
            }
            String reply;
            synchronized (db) {
                if (method.equals("GET")) reply = Json.write(getAt(path));
                else if (method.equals("PUT")) {
                    Object v = stamp(Json.parse(body));
                    String[] parts = path.replaceAll("^/|/$", "").split("/");
                    node(String.join("/", Arrays.copyOf(parts, parts.length - 1)), true).put(parts[parts.length - 1], v);
                    notify(path, "put", v); reply = Json.write(v);
                } else if (method.equals("PATCH")) {
                    @SuppressWarnings("unchecked") Map<String, Object> v = (Map<String, Object>) stamp(Json.parse(body));
                    node(path, true).putAll(v);
                    notify(path, "patch", v); reply = Json.write(v);
                } else { // DELETE
                    String[] parts = path.replaceAll("^/|/$", "").split("/");
                    Map<String, Object> parent = node(String.join("/", Arrays.copyOf(parts, parts.length - 1)), false);
                    if (parent != null) parent.remove(parts[parts.length - 1]);
                    notify(path, "put", null); reply = "null";
                }
            }
            byte[] b = reply.getBytes(StandardCharsets.UTF_8);
            x.sendResponseHeaders(200, b.length); x.getResponseBody().write(b); x.close();
        });
        s.start();
        String base = "http://127.0.0.1:" + s.getAddress().getPort() + "/";

        check("json write", "{\"a\":\"x\\\"y\",\"b\":[1,true,null],\"c\":{\".sv\":\"timestamp\"}}",
                Json.write(new LinkedHashMap<>(Map.of("a", "x\"y"))).replace("}", "") + ",\"b\":[1,true,null],\"c\":" + Json.write(Room.serverTime()) + "}");
        check("json round trip", "é\n\"", Json.text(Json.object(Json.write(Map.of("k", "é\n\""))), "k"));

        // Host creates a room; a stale one with the same code is reused, a live one is skipped.
        Room host = Room.create(base, "Ravi", true, 300, 3, new Random(1));
        check("code format", true, host.code.matches("\\d{4}"));
        Map<String, Object> st = host.get();
        check("state", "waiting", Json.text(st, "state"));
        check("server time", true, Math.abs(Json.number(st, "created", 0) - System.currentTimeMillis()) < 5000);
        check("clock", 300000, Json.number(st, "wms", 0));
        Room other = Room.create(base, "Asha", false, 0, 0, new Random(1));
        check("live room not reused", false, other.code.equals(host.code));
        check("spaced", "4 8 2 1", Room.spaced("4821"));

        // Both listen.
        List<Map<String, Object>> hostSeen = new CopyOnWriteArrayList<>(), guestSeen = new CopyOnWriteArrayList<>();
        Lichess.Handle hh = new Lichess.Handle(), gh = new Lichess.Handle();
        Thread ht = new Thread(() -> { try { host.listen(hostSeen::add, hh); } catch (IOException e) { System.out.println("host listen " + e); } });
        ht.start();
        Thread.sleep(300);
        Room guest = new Room(base, host.code);
        Map<String, Object> joined = guest.join("Meera");
        check("joined", "playing", Json.text(joined, "state"));
        try { new Room(base, host.code).join("Late"); bad++; } catch (IOException e) { check("second join refused", true, e.getMessage().contains("already started")); }
        try { new Room(base, "0000".equals(host.code) ? "0001" : "0000").join("X"); bad++; } catch (IOException e) { check("no room", true, e.getMessage().contains("no room")); }
        Thread gt = new Thread(() -> { try { guest.listen(guestSeen::add, gh); } catch (IOException e) { System.out.println("guest listen " + e); } });
        gt.start();
        Thread.sleep(300);
        check("host sees guest", "Meera", Json.text(hostSeen.get(hostSeen.size() - 1), "guest"));

        host.move("e2e4", true, 299000, "");
        Thread.sleep(300);
        Map<String, Object> g = guestSeen.get(guestSeen.size() - 1);
        check("guest sees move", "e2e4", Json.text(g, "moves"));
        check("guest sees clock", 299000, Json.number(g, "wms", 0));
        guest.move("e2e4 e7e5", false, 297000, "");
        guest.seen(false);
        guest.offer("b:draw");
        Thread.sleep(300);
        Map<String, Object> h = hostSeen.get(hostSeen.size() - 1);
        check("host sees reply", "e2e4 e7e5", Json.text(h, "moves"));
        check("host sees offer", "b:draw", Json.text(h, "offer"));
        check("heartbeat", true, Json.number(Json.map(h, "seen"), "b", 0) > 0);
        host.offer("");
        host.takeback("e2e4");
        Thread.sleep(300);
        check("takeback", "e2e4", Json.text(guestSeen.get(guestSeen.size() - 1), "moves"));
        host.result("resign|black");
        Thread.sleep(300);
        g = guestSeen.get(guestSeen.size() - 1);
        check("result", "resign|black", Json.text(g, "result"));
        check("over", "over", Json.text(g, "state"));
        Room reuse = Room.create(base, "Kiran", true, 0, 0, new Random(1));
        check("finished room code reused", host.code, reuse.code);
        hh.close(); gh.close(); ht.join(3000); gt.join(3000);
        check("listeners stop", false, ht.isAlive() || gt.isAlive());
        other.delete();
        check("deleted", null, other.get());
        s.stop(0);
        System.out.println(bad == 0 ? "ROOM TESTS PASSED" : bad + " FAILURES");
        System.exit(bad == 0 ? 0 : 1);
    }
}
