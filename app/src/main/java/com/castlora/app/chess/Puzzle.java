package com.castlora.app.chess;

import java.util.ArrayList;
import java.util.List;

/** A puzzle: the player moves first, then the solution alternates player and opponent moves. */
public final class Puzzle {
    public static final String[] CATEGORIES = {"mate1", "mate2", "mate3", "mate4", "tactics", "endgame"};
    public static final String[] NAMES = {"Mate in 1", "Mate in 2", "Mate in 3", "Mate in 4", "Middlegame tactics", "Endgame"};

    public final String category;
    public final int number; // 1-based within its category
    public final int rating;
    public final String fen;
    public final String[] moves;

    private Puzzle(String category, int number, int rating, String fen, String moves) {
        this.category = category;
        this.number = number;
        this.rating = rating;
        this.fen = fen;
        this.moves = moves.trim().split("\\s+");
    }

    public boolean isMate() { return category.startsWith("mate"); }

    public String categoryName() {
        for (int i = 0; i < CATEGORIES.length; i++) if (CATEGORIES[i].equals(category)) return NAMES[i];
        return category;
    }

    /** Lines of: category, rating, FEN, moves, separated by tabs. */
    public static List<Puzzle> parse(String tsv) {
        List<Puzzle> out = new ArrayList<Puzzle>();
        int[] counts = new int[CATEGORIES.length];
        for (String line : tsv.split("\n")) {
            String[] p = line.split("\t");
            if (p.length < 4) continue;
            int c = 0;
            while (c < CATEGORIES.length && !CATEGORIES[c].equals(p[0])) c++;
            if (c == CATEGORIES.length) continue;
            out.add(new Puzzle(p[0], ++counts[c], Integer.parseInt(p[1]), p[2], p[3]));
        }
        return out;
    }
}
