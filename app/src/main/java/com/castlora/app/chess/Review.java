package com.castlora.app.chess;

/** Labels for moves in a game review, judged by how much winning chance a move gives away. */
public final class Review {
    public static final char BOOK = 'B', BEST = 'S', EXCELLENT = 'E', GOOD = 'G', INACCURACY = 'I', MISTAKE = 'M', BLUNDER = 'X';

    private Review() {}

    /** Winning chance, 0 to 100, for a score in centipawns (the curve Lichess uses). */
    public static double winChance(int value) {
        int cp = Math.max(-10000, Math.min(10000, value));
        return 50 + 50 * (2 / (1 + Math.exp(-0.00368208 * cp)) - 1);
    }

    /** bestValue and playedValue are both from the moving side's point of view. */
    public static char tag(int bestValue, int playedValue, boolean isBest, boolean book) {
        if (book) return BOOK;
        if (isBest) return BEST;
        double loss = winChance(bestValue) - winChance(playedValue);
        if (loss < 2) return EXCELLENT;
        if (loss < 5) return GOOD;
        if (loss < 10) return INACCURACY;
        if (loss < 20) return MISTAKE;
        return BLUNDER;
    }

    public static String describe(char tag) {
        switch (tag) {
            case BOOK: return "Book move";
            case BEST: return "Best move";
            case EXCELLENT: return "Excellent";
            case GOOD: return "Good";
            case INACCURACY: return "Inaccuracy";
            case MISTAKE: return "Mistake";
            case BLUNDER: return "Blunder";
            default: return "";
        }
    }

    public static boolean isError(char tag) {
        return tag == INACCURACY || tag == MISTAKE || tag == BLUNDER;
    }

    /** For example "White: 1 blunder, 2 mistakes. Black: no mistakes." */
    public static String summary(String tags, boolean whiteMovedFirst) {
        StringBuilder s = new StringBuilder();
        for (int side = 0; side < 2; side++) {
            int[] n = new int[3];
            for (int i = side; i < tags.length(); i += 2) {
                char t = tags.charAt(i);
                if (t == BLUNDER) n[0]++;
                else if (t == MISTAKE) n[1]++;
                else if (t == INACCURACY) n[2]++;
            }
            boolean white = (side == 0) == whiteMovedFirst;
            s.append(white ? "White: " : "Black: ");
            String part = count(n[0], "blunder") + count(n[1], "mistake") + count(n[2], "inaccuracy");
            s.append(part.isEmpty() ? "no mistakes. " : part.substring(0, part.length() - 2) + ". ");
        }
        return s.toString().trim();
    }

    private static String count(int n, String word) {
        if (n == 0) return "";
        String plural = word.endsWith("y") ? word.substring(0, word.length() - 1) + "ies" : word + "s";
        return n + " " + (n == 1 ? word : plural) + ", ";
    }
}
