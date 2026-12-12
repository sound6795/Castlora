package com.castlora.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.View;
import android.widget.LinearLayout;

import com.castlora.app.chess.Move;
import com.castlora.app.chess.Position;
import com.castlora.app.chess.Speak;

import java.util.Set;

/** 64 separate squares, so that TalkBack can read each one as a finger moves over the board. */
final class BoardView extends LinearLayout {
    interface Listener {
        void onSquare(int square);
    }

    static final String[] THEMES = {"Classic green", "Wood brown", "Grey blue", "High contrast black and white",
            "Low vision yellow and blue"};
    // light, dark, last move on light, last move on dark
    private static final String[][] COLOURS = {
            {"#EEEED2", "#769656", "#F6F682", "#BBCB2B"},
            {"#F0D9B5", "#B58863", "#E8E46A", "#B6A93A"},
            {"#DEE3E6", "#7D97A6", "#E9EA9A", "#A7B35E"},
            {"#FFFFFF", "#555555", "#FFE680", "#B89A00"},
            {"#FFE600", "#1F3FA6", "#FFB24D", "#D9761A"}};
    static final String[] PIECE_SIZES = {"Normal", "Large", "Extra large"};
    static final String[] DOT_SIZES = {"Small", "Medium", "Large"};

    /** How the board looks; read from settings. */
    static final class Style {
        int theme, pieceSize = 1, dotSize = 1;
        boolean coordinates = true, thickOutline = true, lastMove = true;

        static Style from(Store s) {
            Style st = new Style();
            st.theme = Math.max(0, Math.min(THEMES.length - 1, s.num("theme", 0)));
            st.pieceSize = s.num("pieceSize", 1);
            st.dotSize = s.num("dotSize", 1);
            st.coordinates = s.flag("coordinates", true);
            st.thickOutline = s.flag("thickOutline", true);
            st.lastMove = s.flag("lastMove", true);
            return st;
        }
    }

    // Solid glyphs for both colours. The trailing selector stops them being drawn as emoji.
    private static final String[] GLYPHS = {"", "♟︎", "♞︎", "♝︎", "♜︎", "♛︎", "♚︎"};
    static final int NONE = 0, DOT = 1, RING = 2;

    /** One square, drawn by hand so that pieces get a clear outline and moves get small marks. */
    private static final class Square extends View {
        int piece, mark, background, coordColour;
        boolean selected;
        String rankLabel, fileLabel;
        Style style = new Style();
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        Square(Context c) {
            super(c);
            paint.setTextAlign(Paint.Align.CENTER);
        }

        @Override protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight(), s = Math.min(w, h);
            canvas.drawColor(background);
            paint.setStyle(Paint.Style.FILL);
            if (style.coordinates) {
                paint.setTypeface(Typeface.DEFAULT_BOLD);
                paint.setColor(coordColour);
                paint.setTextSize(s * 0.24f);
                if (rankLabel != null) canvas.drawText(rankLabel, s * 0.14f, s * 0.26f, paint);
                if (fileLabel != null) canvas.drawText(fileLabel, w - s * 0.13f, h - s * 0.07f, paint);
            }
            if (selected) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setColor(Color.parseColor("#E0007A"));
                paint.setStrokeWidth(s * 0.09f);
                float i = s * 0.045f;
                canvas.drawRect(i, i, w - i, h - i, paint);
            }
            float[] dot = {0.11f, 0.15f, 0.2f};
            if (mark == DOT) {
                // Dark dot with a white edge, visible on light and dark squares alike.
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(Color.parseColor("#E0141414"));
                float r = s * dot[style.dotSize];
                canvas.drawCircle(w / 2, h / 2, r, paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setColor(Color.WHITE);
                paint.setStrokeWidth(s * 0.03f);
                canvas.drawCircle(w / 2, h / 2, r, paint);
            } else if (mark == RING) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setColor(Color.parseColor("#E0141414"));
                paint.setStrokeWidth(s * (0.05f + 0.02f * style.dotSize));
                canvas.drawCircle(w / 2, h / 2, s * 0.44f, paint);
            }
            if (piece != 0) {
                float[] scale = {0.74f, 0.84f, 0.95f};
                paint.setTypeface(Typeface.DEFAULT);
                paint.setTextSize(s * scale[style.pieceSize]);
                Paint.FontMetrics fm = paint.getFontMetrics();
                float y = h / 2 - (fm.ascent + fm.descent) / 2;
                String g = GLYPHS[Math.abs(piece)];
                boolean white = piece > 0;
                // Outline first, in the opposite colour, then the fill.
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeJoin(Paint.Join.ROUND);
                paint.setStrokeWidth(s * (style.thickOutline ? 0.075f : 0.035f) * (white ? 1f : 0.7f));
                paint.setColor(white ? Color.BLACK : Color.WHITE);
                canvas.drawText(g, w / 2, y, paint);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(white ? Color.WHITE : Color.BLACK);
                canvas.drawText(g, w / 2, y, paint);
            }
        }
    }

    private final Square[] cells = new Square[64];
    private final int[] squareOf = new int[64];

    BoardView(Context context, final Listener listener) {
        super(context);
        setOrientation(VERTICAL);
        for (int r = 0; r < 8; r++) {
            LinearLayout row = new LinearLayout(context);
            row.setBaselineAligned(false);
            for (int c = 0; c < 8; c++) {
                final int index = r * 8 + c;
                Square cell = new Square(context);
                cell.setFocusable(true);
                cell.setClickable(true);
                cell.setOnClickListener(new OnClickListener() {
                    @Override public void onClick(View v) {
                        listener.onSquare(squareOf[index]);
                    }
                });
                cells[index] = cell;
                row.addView(cell, new LayoutParams(0, LayoutParams.MATCH_PARENT, 1));
            }
            addView(row, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1));
        }
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int size = Math.min(MeasureSpec.getSize(widthSpec), MeasureSpec.getSize(heightSpec));
        int exact = MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY);
        super.onMeasure(exact, exact);
    }

    /**
     * targets: squares the selected piece can move to. victims: pawns that can be taken en passant,
     * which can also be tapped to make that capture.
     */
    void show(Position p, boolean flipped, int selected, Set<Integer> targets, Set<Integer> victims, Move last, Style style) {
        String[] col = COLOURS[style.theme];
        for (int i = 0; i < 64; i++) {
            int r = i / 8, c = i % 8;
            int sq = flipped ? r * 8 + (7 - c) : (7 - r) * 8 + c;
            squareOf[i] = sq;
            boolean light = (sq / 8 + sq % 8) % 2 == 1;
            boolean lastSq = style.lastMove && last != null && (sq == last.from || sq == last.to);
            Square cell = cells[i];
            cell.style = style;
            cell.background = Color.parseColor(lastSq ? col[light ? 2 : 3] : col[light ? 0 : 1]);
            cell.coordColour = Color.parseColor(col[light ? 1 : 0]);
            cell.rankLabel = c == 0 ? String.valueOf((char) ('1' + sq / 8)) : null;
            cell.fileLabel = r == 7 ? String.valueOf((char) ('a' + sq % 8)) : null;
            int piece = p.board[sq];
            cell.piece = piece;
            cell.selected = sq == selected;
            boolean target = targets.contains(sq), victim = victims.contains(sq);
            cell.mark = victim || (target && piece != 0) ? RING : target ? DOT : NONE;
            String label = Speak.square(p, sq);
            if (sq == selected) label += ", selected";
            if (victim) label += ", can capture en passant";
            else if (target) label += piece != 0 ? ", can capture" : p.ep == sq && !victims.isEmpty() ? ", en passant" : ", can move here";
            cell.setContentDescription(label);
            cell.invalidate();
        }
    }
}
