package com.castlora.app.chess;

import java.util.HashMap;
import java.util.Map;

/** Positions from named openings (the Lichess chess-openings list, public domain). */
public final class Book {
    private final Map<String, String> names = new HashMap<String, String>();

    public Book(String tsv) {
        for (String line : tsv.split("\n")) {
            int tab = line.indexOf('\t');
            if (tab > 0) names.put(line.substring(0, tab), line.substring(tab + 1).trim());
        }
    }

    public boolean contains(Position p) { return names.containsKey(p.bookKey()); }

    /** The opening's name if a named line ends here, otherwise "". */
    public String name(Position p) {
        String n = names.get(p.bookKey());
        return n == null ? "" : n;
    }

    public int size() { return names.size(); }
}
