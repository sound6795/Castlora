package com.castlora.app.online;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

/** Plain logic for a Lichess game: syncing moves, clocks and results. No Android code, so it can be tested. */
public final class OnlineGame {
    private OnlineGame() {}

    /** Moves to add to the local game, or null if the local game must be rebuilt from scratch (a takeback). */
    public static List<String> newMoves(List<String> local, List<String> server) {
        if (server.size() < local.size()) return null;
        for (int i = 0; i < local.size(); i++) if (!local.get(i).equals(server.get(i))) return null;
        return server.subList(local.size(), server.size());
    }

    public static List<String> split(String moves) {
        String t = moves == null ? "" : moves.trim();
        return t.isEmpty() ? new java.util.ArrayList<String>() : Arrays.asList(t.split("\\s+"));
    }

    public static boolean finished(String status) {
        return !status.isEmpty() && !status.equals("started") && !status.equals("created");
    }

    /** A sentence for the end of a game, for example "Black wins on time." */
    public static String result(String status, String winner, String whiteName, String blackName) {
        String w = winner.equals("white") ? "White" : winner.equals("black") ? "Black" : "";
        String loser = winner.equals("white") ? "Black" : "White";
        switch (status) {
            case "mate": return w + " wins by checkmate.";
            case "resign": return w + " wins. " + loser + " resigned.";
            case "outoftime": case "timeout": return w.isEmpty() ? "Draw on time." : w + " wins on time.";
            case "stalemate": return "Draw by stalemate.";
            case "draw": return "Draw.";
            case "insufficientMaterialClaim": return "Draw: not enough pieces to checkmate.";
            case "aborted": return "The game was aborted.";
            case "noStart": return "The game did not start.";
            case "cheat": return w.isEmpty() ? "Game ended by Lichess." : w + " wins. Game ended by Lichess.";
            default: return w.isEmpty() ? "The game is over." : w + " wins.";
        }
    }

    /** For example "4 minutes 5 seconds". */
    public static String spokenTime(long millis) {
        long s = Math.max(0, (millis + 999) / 1000);
        long h = s / 3600, m = (s / 60) % 60, sec = s % 60;
        StringBuilder b = new StringBuilder();
        if (h > 0) b.append(h).append(h == 1 ? " hour " : " hours ");
        if (m > 0) b.append(m).append(m == 1 ? " minute " : " minutes ");
        if (sec > 0 || b.length() == 0) b.append(sec).append(sec == 1 ? " second" : " seconds");
        return b.toString().trim();
    }

    /** For example "4:05" or "1:02:03". */
    public static String shownTime(long millis) {
        long s = Math.max(0, (millis + 999) / 1000);
        long h = s / 3600, m = (s / 60) % 60, sec = s % 60;
        return h > 0 ? String.format("%d:%02d:%02d", h, m, sec) : String.format("%d:%02d", m, sec);
    }

    /** For example "Blitz, 5 minutes plus 3 seconds" or "Correspondence, 3 days per move". */
    public static String timeControl(Map<String, Object> tc) {
        String type = Json.text(tc, "type");
        if (type.equals("clock")) {
            long limit = Json.number(tc, "limit", 0), inc = Json.number(tc, "increment", 0);
            return speed(limit, inc) + ", " + spokenTime(limit * 1000) + (inc > 0 ? " plus " + spokenTime(inc * 1000) : "");
        }
        if (type.equals("correspondence")) {
            long d = Json.number(tc, "daysPerTurn", 1);
            return "Correspondence, " + d + (d == 1 ? " day" : " days") + " per move";
        }
        return "No time limit";
    }

    /** Profile lines from a Lichess account: games, wins, losses, draws and ratings. */
    public static List<String> accountStats(Map<String, Object> account) {
        List<String> out = new java.util.ArrayList<String>();
        Map<String, Object> count = Json.map(account, "count");
        out.add("Games played: " + Json.number(count, "all", 0));
        out.add("Won: " + Json.number(count, "win", 0));
        out.add("Lost: " + Json.number(count, "loss", 0));
        out.add("Drawn: " + Json.number(count, "draw", 0));
        long playing = Json.number(count, "playing", 0);
        if (playing > 0) out.add("Games in progress: " + playing);
        Map<String, Object> perfs = Json.map(account, "perfs");
        String[] keys = {"bullet", "blitz", "rapid", "classical", "correspondence", "puzzle"};
        String[] names = {"Bullet", "Blitz", "Rapid", "Classical", "Correspondence", "Puzzle"};
        for (int i = 0; i < keys.length; i++) {
            Map<String, Object> p = Json.map(perfs, keys[i]);
            if (p == null) continue;
            long games = Json.number(p, "games", 0), rating = Json.number(p, "rating", 0);
            if (games == 0 && !keys[i].equals("puzzle")) continue;
            out.add(names[i] + " rating: " + rating + (Json.flag(p, "prov") ? ", provisional" : "") + ", "
                    + games + (keys[i].equals("puzzle") ? " puzzles" : games == 1 ? " game" : " games"));
        }
        return out;
    }

    /** Lichess speed names: estimated game time = limit + 40 * increment. */
    public static String speed(long limitSeconds, long increment) {
        long t = limitSeconds + 40 * increment;
        if (t < 30) return "UltraBullet";
        if (t < 180) return "Bullet";
        if (t < 480) return "Blitz";
        if (t < 1500) return "Rapid";
        return "Classical";
    }
}
