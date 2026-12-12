package com.castlora.app;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Everything the app remembers, kept on the phone only. */
final class Store {
    private final SharedPreferences prefs;

    Store(Context c) {
        prefs = c.getSharedPreferences("castlora", Context.MODE_PRIVATE);
        // 1.0.2 had a single high contrast switch.
        if (prefs.getBoolean("contrast", false) && !prefs.contains("theme")) setNum("theme", 3);
    }

    boolean flag(String key, boolean def) { return prefs.getBoolean(key, def); }

    void setFlag(String key, boolean value) { prefs.edit().putBoolean(key, value).apply(); }

    int num(String key, int def) { return prefs.getInt(key, def); }

    void setNum(String key, int value) { prefs.edit().putInt(key, value).apply(); }

    String text(String key) { return prefs.getString(key, ""); }

    void setText(String key, String value) { prefs.edit().putString(key, value).apply(); }

    int count(String key) { return prefs.getInt(key, 0); }

    void add(String key) { prefs.edit().putInt(key, count(key) + 1).apply(); }

    private Set<String> set(String key) { return prefs.getStringSet(key, new HashSet<String>()); }

    private void addTo(String key, String value) {
        HashSet<String> s = new HashSet<String>(set(key));
        s.add(value);
        prefs.edit().putStringSet(key, s).apply();
    }

    boolean solved(String fen) { return set("solved").contains(fen); }

    void markSolved(String fen) { addTo("solved", fen); }

    int solvedCount() { return set("solved").size(); }

    boolean attempted(String fen) { return set("attempted").contains(fen); }

    void markAttempted(String fen) { addTo("attempted", fen); }

    int attemptedCount() { return set("attempted").size(); }

    /** Puzzle rating; starts from the player type until the first puzzle is rated. */
    int puzzleRating() {
        int[] start = {800, 1200, 1600};
        return prefs.getInt("puzzleRating", start[Math.max(0, Math.min(2, num("playerType", 0)))]);
    }

    void setPuzzleRating(int r) { setNum("puzzleRating", r); }

    /** Finished games, newest first. Each entry is {title, moves, review}. Review may be empty. */
    List<String[]> history() {
        List<String[]> out = new ArrayList<String[]>();
        for (String line : text("history").split("\n")) {
            String[] parts = line.split("\\|", 3);
            if (parts.length >= 2) out.add(new String[] {parts[0], parts[1], parts.length == 3 ? parts[2] : ""});
        }
        return out;
    }

    private void writeHistory(List<String[]> games) {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < games.size() && i < 30; i++) {
            String[] g = games.get(i);
            if (s.length() > 0) s.append('\n');
            s.append(g[0].replace('|', ' ').replace('\n', ' ')).append('|').append(g[1]).append('|').append(g[2]);
        }
        setText("history", s.toString());
    }

    void addHistory(String title, String moves) {
        List<String[]> games = history();
        games.add(0, new String[] {title, moves, ""});
        writeHistory(games);
    }

    void setReview(int index, String moves, String review) {
        List<String[]> games = history();
        if (index < 0 || index >= games.size() || !games.get(index)[1].equals(moves)) return;
        games.get(index)[2] = review;
        writeHistory(games);
    }
}
