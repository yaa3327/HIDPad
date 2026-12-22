package com.yaa3327.hidpad;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.TextView;

/** 极简 UI 工具：圆角、水波纹、文字按钮；颜色同时支持深色/浅色两套 */
public final class Ui {

    public static boolean DARK = true;

    public static int BG;
    public static int CARD;
    public static int CARD2;
    public static int STROKE;
    public static int TEXT;
    public static int SUB;
    public static int ACCENT;
    public static int GOOD;
    public static int WARN;
    public static int BAD;

    public static int BAR;
    public static int TABSEL;
    public static int SHEET;
    public static int RIPPLE;
    public static int INNER;
    public static int PRESS;
    public static int HINT;
    public static int KEY_ALT;
    public static int KEY_DOWN_FILL;

    static {
        apply(true);
    }

    /** 切换配色（true=深色） */
    public static void apply(boolean dark) {
        DARK = dark;
        ACCENT = 0xFF3D7BFF;
        if (dark) {
            BG = 0xFF0B0E13;
            CARD = 0xFF161B23;
            CARD2 = 0xFF1F2733;
            STROKE = 0xFF2A3340;
            TEXT = 0xFFE9EEF6;
            SUB = 0xFF8B96A6;
            GOOD = 0xFF35D07F;
            WARN = 0xFFFFB020;
            BAD = 0xFFFF5A5A;
            BAR = 0xFF12161D;
            TABSEL = 0xFF22304A;
            SHEET = 0xFF1A212B;
            RIPPLE = 0x33FFFFFF;
            INNER = 0x14FFFFFF;
            PRESS = 0x22FFFFFF;
            HINT = 0x66FFFFFF;
            KEY_ALT = 0xFF2B3543;
            KEY_DOWN_FILL = 0xFF3A4757;
        } else {
            BG = 0xFFF3F5F9;
            CARD = 0xFFFFFFFF;
            CARD2 = 0xFFE7ECF4;
            STROKE = 0xFFD5DCE7;
            TEXT = 0xFF12161C;
            SUB = 0xFF6B7686;
            GOOD = 0xFF13A05F;
            WARN = 0xFFD2860A;
            BAD = 0xFFE2483D;
            BAR = 0xFFE9EDF4;
            TABSEL = 0xFFDCE7FF;
            SHEET = 0xFFFFFFFF;
            RIPPLE = 0x22000000;
            INNER = 0x14000000;
            PRESS = 0x1F000000;
            HINT = 0x66000000;
            KEY_ALT = 0xFFD6DEEB;
            KEY_DOWN_FILL = 0xFFBECBDD;
        }
    }

    private Ui() {}

    public static int dp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                c.getResources().getDisplayMetrics()));
    }

    public static GradientDrawable round(int color, float radiusDp, Context c) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(c, radiusDp));
        return d;
    }

    public static GradientDrawable round(int color, float radiusDp, int strokeColor, Context c) {
        GradientDrawable d = round(color, radiusDp, c);
        d.setStroke(dp(c, 1), strokeColor);
        return d;
    }

    public static RippleDrawable ripple(Context c, int color, float radiusDp) {
        return new RippleDrawable(ColorStateList.valueOf(RIPPLE), round(color, radiusDp, c), null);
    }

    public static TextView text(Context c, String s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(t.getTypeface(), android.graphics.Typeface.BOLD);
        return t;
    }

    /** 胶囊按钮 */
    public static TextView pill(Context c, String label, int bg, int fg, float sp) {
        TextView t = new TextView(c);
        t.setText(label);
        t.setTextSize(sp);
        t.setTextColor(fg);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        t.setPadding(dp(c, 10), dp(c, 9), dp(c, 10), dp(c, 9));
        t.setBackground(ripple(c, bg, 11));
        t.setClickable(true);
        t.setFocusable(true);
        return t;
    }

    /** 只画背景、不接收点击的圆角块 */
    public static View block(Context c, int color, float radiusDp) {
        View v = new View(c);
        v.setBackground(round(color, radiusDp, c));
        return v;
    }
}
