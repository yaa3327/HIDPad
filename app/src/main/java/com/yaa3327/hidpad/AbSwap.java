package com.yaa3327.hidpad;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * A/B 互换开关。
 *
 * Xbox 手柄：A 在右下、B 在右侧；Switch 手柄：A 在右侧、B 在下侧 —— 两者物理位置正好对调。
 * 打开后把按钮位 bit0(A) 与 bit1(B) 对调，主机上看到的 A/B 就和手里那个手柄的丝印一致。
 * 只改报文字节，不用重连。
 */
public final class AbSwap {

    private static final String KEY = "pad_ab_swap";

    private static boolean on;

    private AbSwap() {}

    public static void load(Context c) {
        on = c.getSharedPreferences("hidpad", Context.MODE_PRIVATE).getBoolean(KEY, false);
    }

    /** true = 已对调（Switch 布局） */
    public static boolean isOn() {
        return on;
    }

    public static void set(Context c, boolean v) {
        on = v;
        c.getSharedPreferences("hidpad", Context.MODE_PRIVATE)
                .edit().putBoolean(KEY, v).apply();
    }
}
