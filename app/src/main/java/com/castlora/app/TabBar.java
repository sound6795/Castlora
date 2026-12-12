package com.castlora.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.LinearLayout;

/** Bottom navigation tabs. TalkBack reads each as "Play, tab, 1 of 4", with the selected state. */
final class TabBar extends LinearLayout {
    interface Listener {
        void onTab(int index);
    }


    private final class Tab extends View {
        final int index;
        final String label;
        boolean chosen;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        Tab(Context c, int index, String label) {
            super(c);
            this.index = index;
            this.label = label;
            setFocusable(true);
            setClickable(true);
            setContentDescription(label);
            setAccessibilityDelegate(new AccessibilityDelegate() {
                @Override public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                    super.onInitializeAccessibilityNodeInfo(host, info);
                    info.setClassName("android.app.ActionBar$Tab");
                    info.setSelected(chosen);
                    info.getExtras().putCharSequence("AccessibilityNodeInfo.roleDescription", "Tab");
                    info.setCollectionItemInfo(AccessibilityNodeInfo.CollectionItemInfo.obtain(0, 1, Tab.this.index, 1, false, chosen));
                }
            });
        }

        /** A fixed height that grows with the phone's font size; never the whole screen. */
        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            int want = dp(44) + Math.round(sp(15) * 1.6f);
            setMeasuredDimension(getDefaultSize(getSuggestedMinimumWidth(), widthSpec), resolveSize(want, heightSpec));
        }

        @Override protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight();
            int colour = chosen ? ui.tabSelectedText : ui.tabText;
            if (chosen) {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(ui.tabSelectedBackground);
                canvas.drawRect(0, 0, w, h, paint);
                paint.setColor(ui.contrast() ? 0xFF000000 : ui.tabSelectedText);
                canvas.drawRect(0, 0, w, dp(4), paint);
            }
            float cx = w / 2, cy = h * 0.38f, r = Math.min(w, h) * 0.17f;
            paint.setColor(colour);
            paint.setStrokeWidth(dp(2.5f));
            paint.setStrokeCap(Paint.Cap.ROUND);
            drawIcon(canvas, cx, cy, r);
            paint.setStyle(Paint.Style.FILL);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTypeface(chosen ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            paint.setTextSize(sp(15));
            canvas.drawText(label, cx, h - dp(9), paint);
        }

        private void drawIcon(Canvas c, float x, float y, float r) {
            if (index == 0) { // knight
                paint.setStyle(Paint.Style.FILL);
                paint.setTextAlign(Paint.Align.CENTER);
                paint.setTextSize(r * 2.6f);
                c.drawText("♞︎", x, y + r * 0.95f, paint);
            } else if (index == 1) { // puzzle piece
                paint.setStyle(Paint.Style.FILL);
                c.drawRoundRect(new RectF(x - r, y - r * 0.7f, x + r * 0.8f, y + r), r * 0.2f, r * 0.2f, paint);
                c.drawCircle(x - r * 0.1f, y - r * 0.75f, r * 0.35f, paint);
                c.drawCircle(x + r * 0.85f, y + r * 0.15f, r * 0.35f, paint);
            } else if (index == 2) { // magnifier
                paint.setStyle(Paint.Style.STROKE);
                c.drawCircle(x - r * 0.2f, y - r * 0.2f, r * 0.7f, paint);
                c.drawLine(x + r * 0.3f, y + r * 0.3f, x + r, y + r, paint);
            } else { // three lines
                paint.setStyle(Paint.Style.STROKE);
                for (int i = -1; i <= 1; i++) c.drawLine(x - r, y + i * r * 0.65f, x + r, y + i * r * 0.65f, paint);
            }
        }
    }

    private final Tab[] tabs;
    private final Palette ui;

    TabBar(Context c, String[] labels, int selected, Palette ui, final Listener listener) {
        super(c);
        this.ui = ui;
        setBackgroundColor(ui.tabBackground);
        setElevation(dp(8));
        tabs = new Tab[labels.length];
        for (int i = 0; i < labels.length; i++) {
            final Tab t = new Tab(c, i, labels[i]);
            t.chosen = i == selected;
            t.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) { listener.onTab(t.index); }
            });
            tabs[i] = t;
            addView(t, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        }
    }

    @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setClassName("android.widget.TabWidget");
        info.setCollectionInfo(AccessibilityNodeInfo.CollectionInfo.obtain(1, tabs.length, false));
    }

    View tab(int i) { return tabs[i]; }

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private float sp(float v) { return v * getResources().getDisplayMetrics().scaledDensity; }
}
