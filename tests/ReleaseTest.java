import com.sun.net.httpserver.*;
import com.castlora.app.online.*;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

public class ReleaseTest {
    static int bad = 0;
    static void check(String n, Object w, Object g) { if (!String.valueOf(w).equals(String.valueOf(g))) { bad++; System.out.println("FAIL " + n + ": want " + w + " got " + g); } }
    public static void main(String[] a) throws Exception {
        check("newer patch", true, Release.newer("1.5.1", "1.5.0"));
        check("newer minor", true, Release.newer("1.10.0", "1.9.9"));
        check("same", false, Release.newer("1.5.1", "1.5.1"));
        check("older", false, Release.newer("1.4.9", "1.5.0"));
        check("short form", true, Release.newer("1.6", "1.5.9"));
        check("missing part", false, Release.newer("1.5", "1.5.0"));
        HttpServer s = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        s.createContext("/repos/sound6795/Castlora/releases/latest", x -> {
            byte[] b = ("{\"tag_name\":\"v1.6.0\",\"name\":\"Castlora 1.6.0\",\"body\":\"## What's new\\r\\n- **Friends** list\\r\\n- Faster review\","
                    + "\"assets\":[{\"name\":\"Castlora-source.zip\",\"browser_download_url\":\"https://x/src.zip\",\"size\":10},"
                    + "{\"name\":\"Castlora.apk\",\"browser_download_url\":\"https://github.com/sound6795/Castlora/releases/download/v1.6.0/Castlora.apk\",\"size\":81327478}]}")
                    .getBytes(StandardCharsets.UTF_8);
            x.sendResponseHeaders(200, b.length); x.getResponseBody().write(b); x.close();
        });
        s.createContext("/repos/nobody/none/releases/latest", x -> { byte[] b = "{\"message\":\"Not Found\"}".getBytes(); x.sendResponseHeaders(404, b.length); x.getResponseBody().write(b); x.close(); });
        s.start();
        String base = "http://127.0.0.1:" + s.getAddress().getPort();
        Release r = Release.latest(base + "/repos/sound6795/Castlora/releases/latest");
        check("version", "1.6.0", r.version);
        check("apk chosen", true, r.apkUrl.endsWith("/Castlora.apk"));
        check("size", 81327478, r.apkSize);
        check("notes", "What's new - Friends list - Faster review", r.shortNotes());
        check("no release", null, Release.latest(base + "/repos/nobody/none/releases/latest"));
        check("download link", "https://github.com/sound6795/Castlora/releases/latest/download/Castlora.apk", Release.DOWNLOAD);
        s.stop(0);
        System.out.println(bad == 0 ? "RELEASE TESTS PASSED" : bad + " FAILURES");
        System.exit(bad == 0 ? 0 : 1);
    }
}
