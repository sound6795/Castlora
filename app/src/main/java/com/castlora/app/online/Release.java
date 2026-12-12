package com.castlora.app.online;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.List;
import java.util.Map;

/** The newest Castlora release on GitHub, read from the public releases API. */
public final class Release {
    public static final String REPO = "sound6795/Castlora";
    public static final String API = "https://api.github.com/repos/" + REPO + "/releases/latest";
    public static final String PAGE = "https://sound6795.github.io/Castlora/";
    public static final String DOWNLOAD = "https://github.com/" + REPO + "/releases/latest/download/Castlora.apk";

    public final String version, notes, apkUrl;
    public final long apkSize;

    private Release(String version, String notes, String apkUrl, long apkSize) {
        this.version = version;
        this.notes = notes;
        this.apkUrl = apkUrl;
        this.apkSize = apkSize;
    }

    /** Reads a GitHub release. Returns null if it has no APK. */
    @SuppressWarnings("unchecked")
    public static Release parse(Map<String, Object> json) {
        String tag = Json.text(json, "tag_name").replaceFirst("^[vV]", "");
        Object assets = json.get("assets");
        if (tag.isEmpty() || !(assets instanceof List)) return null;
        for (Object a : (List<Object>) assets) {
            Map<String, Object> m = (Map<String, Object>) a;
            if (Json.text(m, "name").toLowerCase(java.util.Locale.ROOT).endsWith(".apk"))
                return new Release(tag, Json.text(json, "body").trim(), Json.text(m, "browser_download_url"), Json.number(m, "size", 0));
        }
        return null;
    }

    public static Release latest() throws IOException {
        return latest(API);
    }

    public static Release latest(String api) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(api).openConnection();
        try {
            c.setConnectTimeout(15000);
            c.setReadTimeout(20000);
            c.setRequestProperty("Accept", "application/vnd.github+json");
            c.setRequestProperty("User-Agent", "Castlora-app");
            int code = c.getResponseCode();
            if (code == 404) return null; // no release yet
            if (code >= 400) throw new IOException("GitHub answered " + code);
            StringBuilder b = new StringBuilder();
            BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream(), "UTF-8"));
            char[] buf = new char[8192];
            int n;
            while ((n = r.read(buf)) > 0) b.append(buf, 0, n);
            return parse(Json.object(b.toString()));
        } finally {
            c.disconnect();
        }
    }

    /** True if version a is newer than version b, comparing numbers: 1.10.0 is newer than 1.9.2. */
    public static boolean newer(String a, String b) {
        String[] x = a.split("[^0-9]+"), y = b.split("[^0-9]+");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int p = i < x.length && !x[i].isEmpty() ? Integer.parseInt(x[i]) : 0;
            int q = i < y.length && !y[i].isEmpty() ? Integer.parseInt(y[i]) : 0;
            if (p != q) return p > q;
        }
        return false;
    }

    /** Release notes cut to a length that is comfortable to hear. */
    public String shortNotes() {
        String t = notes.replaceAll("[#*_`>]", "").replaceAll("\\s*\\n\\s*", " ").trim();
        return t.length() > 400 ? t.substring(0, 400).replaceAll("\\s+\\S*$", "") + "…" : t;
    }
}
