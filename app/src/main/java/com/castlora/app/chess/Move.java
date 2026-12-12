package com.castlora.app.chess;

/** A move from one square to another. Squares are 0..63, a1 = 0, h8 = 63. */
public final class Move {
    public final int from, to, promo; // promo: 0 or Position.KNIGHT..QUEEN

    public Move(int from, int to, int promo) {
        this.from = from;
        this.to = to;
        this.promo = promo;
    }

    public String uci() {
        return Position.name(from) + Position.name(to) + (promo == 0 ? "" : String.valueOf("  nbrq".charAt(promo)));
    }

    @Override public boolean equals(Object o) {
        if (!(o instanceof Move)) return false;
        Move m = (Move) o;
        return m.from == from && m.to == to && m.promo == promo;
    }

    @Override public int hashCode() { return from | (to << 6) | (promo << 12); }

    @Override public String toString() { return uci(); }
}
