package com.castlora.app.online;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Map;

/** The parts of the Lichess API this app uses: sign-in, events, challenges, seeks and Board API games. */
public final class Lichess {
    public static final String SITE = "https://lichess.org";
    public static final String CLIENT_ID = "com.castlora.app";
    public static final String REDIRECT = "com.castlora.app://lichess-login";
    public static final String SCOPES = "board:play challenge:read challenge:write";

    /** Thrown when Lichess answers with an error status. */
    public static final class Refused extends IOException {
        public final int status;
        Refused(int status, String message) {
            super(message);
            this.status = status;
        }
    }

    /** Receives one JSON object per line of a stream. */
    public interface Lines {
        void onLine(Map<String, Object> json);
    }

    /** Lets another thread end a running stream. */
    public static final class Handle {
        private volatile HttpURLConnection connection;
        private volatile boolean closed;

        public void close() {
            closed = true;
            HttpURLConnection c = connection;
            if (c != null) c.disconnect();
        }

        public boolean closed() { return closed; }

        /** Lets other connections (such as room streams) be closed by this handle too. */
        public void attach(HttpURLConnection c) {
            connection = c;
            if (closed) c.disconnect();
        }
    }

    private final String base;
    private final String token;

    public Lichess(String base, String token) {
        this.base = base;
        this.token = token;
    }

    // ----- sign-in -----

    public static String randomString() {
        byte[] b = new byte[48];
        new SecureRandom().nextBytes(b);
        return base64url(b);
    }

    public static String codeChallenge(String verifier) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(verifier.getBytes("US-ASCII"));
            return base64url(d);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** Base64 with the URL-safe alphabet and no padding, as PKCE requires. */
    static String base64url(byte[] b) {
        String abc = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < b.length; i += 3) {
            int n = (b[i] & 0xff) << 16 | (i + 1 < b.length ? (b[i + 1] & 0xff) << 8 : 0) | (i + 2 < b.length ? b[i + 2] & 0xff : 0);
            out.append(abc.charAt(n >> 18 & 63)).append(abc.charAt(n >> 12 & 63));
            if (i + 1 < b.length) out.append(abc.charAt(n >> 6 & 63));
            if (i + 2 < b.length) out.append(abc.charAt(n & 63));
        }
        return out.toString();
    }

    public static String authorizeUrl(String base, String verifier, String state) {
        return base + "/oauth?response_type=code&client_id=" + enc(CLIENT_ID) + "&redirect_uri=" + enc(REDIRECT)
                + "&code_challenge_method=S256&code_challenge=" + enc(codeChallenge(verifier))
                + "&scope=" + enc(SCOPES) + "&state=" + enc(state);
    }

    /** Swaps the code from the sign-in page for an access token. */
    public static String exchange(String base, String code, String verifier) throws IOException {
        Lichess anon = new Lichess(base, null);
        Map<String, Object> r = Json.object(anon.call("POST", "/api/token", "grant_type=authorization_code&code=" + enc(code)
                + "&code_verifier=" + enc(verifier) + "&redirect_uri=" + enc(REDIRECT) + "&client_id=" + enc(CLIENT_ID)));
        String t = Json.text(r, "access_token");
        if (t.isEmpty()) throw new IOException("Lichess did not give an access token");
        return t;
    }

    public void signOut() throws IOException { call("DELETE", "/api/token", null); }

    public Map<String, Object> account() throws IOException { return Json.object(call("GET", "/api/account", null)); }

    // ----- challenges and seeks -----

    /** limitSeconds and increment for a clock game, or days for correspondence (limitSeconds then ignored). */
    public Map<String, Object> challenge(String user, int limitSeconds, int increment, int days, boolean rated, String colour)
            throws IOException {
        String form = "rated=" + rated + "&color=" + enc(colour) + "&variant=standard"
                + (days > 0 ? "&days=" + days : "&clock.limit=" + limitSeconds + "&clock.increment=" + increment);
        Map<String, Object> r = Json.object(call("POST", "/api/challenge/" + enc(user.trim()), form));
        Map<String, Object> inner = Json.map(r, "challenge");
        return inner != null ? inner : r;
    }

    public void accept(String id) throws IOException { call("POST", "/api/challenge/" + id + "/accept", ""); }

    public void decline(String id) throws IOException { call("POST", "/api/challenge/" + id + "/decline", "reason=generic"); }

    public void cancel(String id) throws IOException { call("POST", "/api/challenge/" + id + "/cancel", ""); }

    /**
     * Looks for a random opponent. A real-time seek blocks while it is active (close the handle to cancel);
     * a correspondence seek (days > 0) returns at once.
     */
    public void seek(int minutes, int increment, int days, boolean rated, Handle handle) throws IOException {
        String form = "rated=" + rated + "&variant=standard"
                + (days > 0 ? "&days=" + days : "&time=" + minutes + "&increment=" + increment);
        stream("POST", "/api/board/seek", form, null, handle);
    }

    // ----- playing -----

    public void move(String game, String uci) throws IOException { call("POST", "/api/board/game/" + game + "/move/" + uci, ""); }

    public void resign(String game) throws IOException { call("POST", "/api/board/game/" + game + "/resign", ""); }

    public void abort(String game) throws IOException { call("POST", "/api/board/game/" + game + "/abort", ""); }

    public void draw(String game, boolean yes) throws IOException {
        call("POST", "/api/board/game/" + game + "/draw/" + (yes ? "yes" : "no"), "");
    }

    public void takeback(String game, boolean yes) throws IOException {
        call("POST", "/api/board/game/" + game + "/takeback/" + (yes ? "yes" : "no"), "");
    }

    public void claimVictory(String game) throws IOException { call("POST", "/api/board/game/" + game + "/claim-victory", ""); }

    /** Runs the user's event stream until it ends or the handle is closed. */
    public void events(Lines lines, Handle handle) throws IOException { stream("GET", "/api/stream/event", null, lines, handle); }

    /** Runs one game's stream until the game ends or the handle is closed. */
    public void game(String id, Lines lines, Handle handle) throws IOException {
        stream("GET", "/api/board/game/stream/" + id, null, lines, handle);
    }

    // ----- HTTP -----

    static String enc(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private HttpURLConnection open(String method, String path, String form, int readTimeout) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(base + path).openConnection();
        c.setRequestMethod(method);
        c.setConnectTimeout(15000);
        c.setReadTimeout(readTimeout);
        c.setRequestProperty("User-Agent", "Castlora/1.2 (Android, accessible chess for blind players)");
        c.setRequestProperty("Accept", "application/json, application/x-ndjson");
        if (token != null) c.setRequestProperty("Authorization", "Bearer " + token);
        if (form != null) {
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
            byte[] body = form.getBytes("UTF-8");
            c.setFixedLengthStreamingMode(body.length);
            OutputStream out = c.getOutputStream();
            out.write(body);
            out.close();
        }
        int code = c.getResponseCode();
        if (code >= 400) {
            String msg = readAll(c.getErrorStream());
            c.disconnect();
            String error = msg;
            try {
                Map<String, Object> m = Json.object(msg);
                Object e = m.get("error");
                if (e != null) error = e instanceof Map ? String.valueOf(((Map<?, ?>) e).values()) : String.valueOf(e);
            } catch (RuntimeException ignored) {
                // not JSON
            }
            throw new Refused(code, error.isEmpty() ? "Lichess error " + code : error);
        }
        return c;
    }

    private String call(String method, String path, String form) throws IOException {
        HttpURLConnection c = open(method, path, form, 20000);
        try {
            return readAll(c.getInputStream());
        } finally {
            c.disconnect();
        }
    }

    /** Reads newline-delimited JSON. Empty keep-alive lines arrive every few seconds. */
    private void stream(String method, String path, String form, Lines lines, Handle handle) throws IOException {
        if (handle != null && handle.closed()) return;
        HttpURLConnection c = open(method, path, form, 30000);
        if (handle != null) handle.connection = c;
        try {
            if (handle != null && handle.closed()) return;
            BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream(), "UTF-8"));
            String line;
            while ((line = r.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty() || lines == null) continue;
                try {
                    lines.onLine(Json.object(line));
                } catch (IllegalArgumentException ignored) {
                    // skip a line that is not JSON
                }
            }
        } catch (IOException e) {
            if (handle == null || !handle.closed()) throw e;
        } finally {
            c.disconnect();
        }
    }

    private static String readAll(InputStream in) throws IOException {
        if (in == null) return "";
        StringBuilder b = new StringBuilder();
        BufferedReader r = new BufferedReader(new InputStreamReader(in, "UTF-8"));
        char[] buf = new char[4096];
        int n;
        while ((n = r.read(buf)) > 0) b.append(buf, 0, n);
        r.close();
        return b.toString();
    }
}
