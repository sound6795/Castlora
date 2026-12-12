package com.castlora.app;

import android.content.Context;
import android.content.res.Configuration;

/** The app's colours for the chosen app theme: system, dark (default), light or high contrast. */
final class Palette {
    static final String[] NAMES = {"Dark (default)", "Light", "High contrast, for low vision", "Same as the phone's setting"};
    static final int DARK = 0, LIGHT = 1, CONTRAST = 2, SYSTEM = 3;

    final int kind;          // DARK, LIGHT or CONTRAST after resolving SYSTEM
    final int background, text, note, accent, tabBackground, tabSelectedBackground, tabText, tabSelectedText, divider;

    private Palette(int kind) {
        this.kind = kind;
        if (kind == LIGHT) {
            background = 0xFFFFFFFF; text = 0xFF111111; note = 0xFF222222; accent = 0xFF1B5E20;
            tabBackground = 0xFFFFFFFF; tabSelectedBackground = 0xFFE3F0E3; tabText = 0xFF4A4A4A; tabSelectedText = 0xFF1B5E20;
            divider = 0xFFCCCCCC;
        } else if (kind == CONTRAST) {
            background = 0xFF000000; text = 0xFFFFFFFF; note = 0xFFFFFFFF; accent = 0xFFFFFF00;
            tabBackground = 0xFF000000; tabSelectedBackground = 0xFFFFFF00; tabText = 0xFFFFFFFF; tabSelectedText = 0xFF000000;
            divider = 0xFFFFFF00;
        } else {
            background = 0xFF0E1424; text = 0xFFF4F4F4; note = 0xFFDADDE5; accent = 0xFFFFD400;
            tabBackground = 0xFF161D30; tabSelectedBackground = 0xFF26304A; tabText = 0xFFC8CCD6; tabSelectedText = 0xFFFFD400;
            divider = 0xFF2E3852;
        }
    }

    static int chosen(Store store) { return store.num("appTheme", DARK); }

    static Palette resolve(Context c, Store store) {
        int k = chosen(store);
        if (k == SYSTEM) {
            int night = c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
            k = night == Configuration.UI_MODE_NIGHT_NO ? LIGHT : DARK;
        }
        return new Palette(k);
    }

    int style() {
        return kind == LIGHT ? R.style.AppTheme : kind == CONTRAST ? R.style.AppTheme_Contrast : R.style.AppTheme_Dark;
    }

    boolean contrast() { return kind == CONTRAST; }
}
