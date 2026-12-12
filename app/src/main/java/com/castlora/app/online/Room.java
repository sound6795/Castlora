package com.castlora.app.online;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Random;

/**
 * A game room on a Firebase Realtime Database, reached with its REST API. Two players share a 4-digit code.
 * Room fields: v, host, guest, hostWhite, state (waiting, playing, over), created, limit, inc, moves,
 * wms, bms, offer ("w:draw", "b:takeback" or ""), result ("status|winner" or ""), seen {w, b}.
 */
public final class Room {
    public static final int VERSION = 1;
    private static final long STALE = 6L * 3600 * 1000;

    private final String base;
    public final String code;

    public Room(String base, String code) {
        this.base = base.replaceAll("/+$", "");
        this.code = code;
    }

    /** A value Firebase replaces with its own clock time. */
    public static Map<String, Object> serverTime() {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put(".sv", "timestamp");
        return m;
    }

    private static Map<String, Object> map(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        for (int i = 0; i + 1 < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    /** Makes a new room with a free code. limit and inc in seconds; limit 0 means no clock. */
    public static Room create(String base, String host, boolean hostWhite, int limit, int inc, Random random) throws IOException {
        for (int tries = 0; tries < 30; tries++) {
            Room r = new Room(base, String.format("%04d", random.nextInt(10000)));
            Map<String, Object> old = r.get();
            if (old != null && !"over".equals(Json.text(old, "state"))
                    && System.currentTimeMillis() - Json.number(old, "created", 0) < STALE) continue;
            long ms = limit * 1000L;
            r.send("PUT", "", map("v", VERSION, "host", host, "hostWhite", hostWhite, "state", "waiting",
                    "created", serverTime(), "limit", limit, "inc", inc, "moves", "", "wms", ms, "bms", ms,
                    "offer", "", "result", ""));
            return r;
        }
        throw new IOException("No free room code was found. Please try again.");
    }

    /** Joins a waiting room as the guest. Returns the room. */
    public Map<String, Object> join(String guest) throws IOException {
        Map<String, Object> st = get();
        if (st == null) throw new IOException("There is no room with the code " + spaced(code) + ".");
        if (Json.number(st, "v", 0) != VERSION) throw new IOException("That room was made by a different version of Castlora.");
        if (!"waiting".equals(Json.text(st, "state"))) throw new IOException("That room's game has already started or ended.");
        send("PATCH", "", map("guest", guest, "state", "playing"));
        return get();
    }

    /** After a move: the new move list, the mover's remaining time, and a result if the move ended the game. */
    public void move(String moves, boolean white, long remainingMs, String result) throws IOException {
        Map<String, Object> m = map("moves", moves, white ? "wms" : "bms", remainingMs, "offer", "");
        if (result != null && !result.isEmpty()) {
            m.put("result", result);
            m.put("state", "over");
        }
        send("PATCH", "", m);
    }

    public void offer(String offer) throws IOException { send("PATCH", "", map("offer", offer)); }

    public void takeback(String moves) throws IOException { send("PATCH", "", map("moves", moves, "offer", "")); }

    /** Ends the game, for example "resign|black" or "draw|". */
    public void result(String result) throws IOException { send("PATCH", "", map("result", result, "state", "over", "offer", "")); }

    public void seen(boolean white) throws IOException { send("PATCH", "seen", map(white ? "w" : "b", serverTime())); }

    public void delete() throws IOException { send("DELETE", "", null); }

    public Map<String, Object> get() throws IOException {
        String body = call("GET", url(""), null);
        Object v = Json.parse(body.trim().isEmpty() ? "null" : body);
        @SuppressWarnings("unchecked") Map<String, Object> m = v instanceof Map ? (Map<String, Object>) v : null;
        return m;
    }

    /** "4 8 2 1", so a screen reader says the digits one by one. */
    public static String spaced(String code) {
        StringBuilder b = new StringBuilder();
        for (char c : code.toCharArray()) b.append(b.length() == 0 ? "" : " ").append(c);
        return b.toString();
    }

    // ----- live updates -----

    /**
     * Streams the room (server-sent events) and calls back with the whole room after every change,
     * until the handle is closed or the connection drops.
     */
    public void listen(Lichess.Lines lines, Lichess.Handle handle) throws IOException {
        if (handle.closed()) return;
        HttpURLConnection c = (HttpURLConnection) new URL(url("")).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(75000);
        c.setRequestProperty("Accept", "text/event-stream");
        c.setInstanceFollowRedirects(true);
        handle.attach(c);
        try {
            if (c.getResponseCode() >= 400) throw new IOException("The room server answered " + c.getResponseCode());
            BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream(), "UTF-8"));
            Map<String, Object> tree = new LinkedHashMap<String, Object>();
            String event = "", line;
            while ((line = r.readLine()) != null) {
                if (line.startsWith("event:")) event = line.substring(6).trim();
                else if (line.startsWith("data:")) {
                    String data = line.substring(5).trim();
                    if (event.equals("put") || event.equals("patch")) {
                        Map<String, Object> d = Json.object(data);
                        apply(tree, Json.text(d, "path"), d.get("data"), event.equals("patch"));
                        lines.onLine(copy(tree));
                    } else if (event.equals("cancel") || event.equals("auth_revoked")) {
                        throw new IOException("The room server stopped the connection.");
                    }
                }
            }
        } catch (IOException e) {
            if (!handle.closed()) throw e;
        } finally {
            c.disconnect();
        }
    }

    /** Applies one put or patch event at a path such as "/" or "/seen/w". */
    @SuppressWarnings("unchecked")
    static void apply(Map<String, Object> tree, String path, Object data, boolean patch) {
        String[] parts = path.replaceAll("^/+|/+$", "").split("/");
        if (parts.length == 1 && parts[0].isEmpty()) parts = new String[0];
        if (parts.length == 0 && !patch) {
            tree.clear();
            if (data instanceof Map) tree.putAll((Map<String, Object>) data);
            return;
        }
        Map<String, Object> node = tree;
        int last = patch ? parts.length : parts.length - 1;
        for (int i = 0; i < last; i++) {
            Object next = node.get(parts[i]);
            if (!(next instanceof Map)) {
                next = new LinkedHashMap<String, Object>();
                node.put(parts[i], next);
            }
            node = (Map<String, Object>) next;
        }
        if (patch) {
            if (data instanceof Map) for (Map.Entry<String, Object> e : ((Map<String, Object>) data).entrySet()) {
                if (e.getValue() == null) node.remove(e.getKey()); else node.put(e.getKey(), e.getValue());
            }
        } else if (data == null) node.remove(parts[last]);
        else node.put(parts[last], data);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> copy(Map<String, Object> m) {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        for (Map.Entry<String, Object> e : m.entrySet())
            out.put(e.getKey(), e.getValue() instanceof Map ? copy((Map<String, Object>) e.getValue()) : e.getValue());
        return out;
    }

    // ----- HTTP -----

    private String url(String path) {
        return base + "/rooms/" + code + (path.isEmpty() ? "" : "/" + path) + ".json";
    }

    private void send(String method, String path, Map<String, Object> body) throws IOException {
        String u = url(path);
        // Android's HTTP client has no PATCH; Firebase accepts POST with this override.
        if (method.equals("PATCH")) { u += "?x-http-method-override=PATCH"; method = "POST"; }
        call(method, u, body == null ? null : Json.write(body));
    }

    private static String call(String method, String u, String json) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(u).openConnection();
        try {
            c.setRequestMethod(method);
            c.setConnectTimeout(15000);
            c.setReadTimeout(20000);
            if (json != null) {
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json");
                byte[] b = json.getBytes("UTF-8");
                c.setFixedLengthStreamingMode(b.length);
                OutputStream o = c.getOutputStream();
                o.write(b);
                o.close();
            }
            int code = c.getResponseCode();
            String text = read(code >= 400 ? c.getErrorStream() : c.getInputStream());
            if (code == 401 || code == 403) throw new IOException("The room server refused the request. Check its rules.");
            if (code >= 400) throw new IOException("The room server answered " + code + ".");
            return text;
        } finally {
            c.disconnect();
        }
    }

    private static String read(InputStream in) throws IOException {
        if (in == null) return "";
        StringBuilder b = new StringBuilder();
        BufferedReader r = new BufferedReader(new InputStreamReader(in, "UTF-8"));
        char[] buf = new char[4096];
        int n;
        while ((n = r.read(buf)) > 0) b.append(buf, 0, n);
        return b.toString();
    }
}
