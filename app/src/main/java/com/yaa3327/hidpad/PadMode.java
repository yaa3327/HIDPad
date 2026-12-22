package com.yaa3327.hidpad;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * 手柄的两套约定，只能二选一：
 *
 * 安卓主机（默认）—— 按钮按 HID 规范的 usage 顺序发（1=A 2=B 3=C 4=X 5=Y 6=Z），
 * 按键布局文件按 usage 查表，所以 X=bit3、Y=bit4 才是对的；扳机写 Brake/Accelerator
 * 那两个字节（Z/Rz 发中位）。
 *
 * PC / Linux / 浏览器（SDL、Chromium、Firefox）—— Linux 的 BTN_X(307) 就是 BTN_NORTH、
 * BTN_Y(308) 就是 BTN_WEST，SDL 按方向把它们换回来，所以必须把 X 放 bit4、Y 放 bit3
 * 才能抵消这次交换；扳机写 Z/Rz 两个字节（Brake/Accelerator 发 0）。
 *
 * 描述符只有一套，两组扳机轴同时声明，所以切换只改报文字节，不用重连、不用重新注册。
 */
public final class PadMode {

    private static final String KEY = "pad_pc_mode";

    private static boolean pc;

    private PadMode() {}

    public static void load(Context c) {
        SharedPreferences sp = c.getSharedPreferences("hidpad", Context.MODE_PRIVATE);
        pc = sp.getBoolean(KEY, false);
    }

    /** true = PC/桌面模式 */
    public static boolean isPc() {
        return pc;
    }

    public static void set(Context c, boolean v) {
        pc = v;
        c.getSharedPreferences("hidpad", Context.MODE_PRIVATE)
                .edit().putBoolean(KEY, v).apply();
    }
}
