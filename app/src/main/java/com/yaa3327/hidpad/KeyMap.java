package com.yaa3327.hidpad;

/** 键码表：US 布局字符 -> HID usage，以及修饰键与消费类用法 */
public final class KeyMap {

    /** 修饰键位（键盘报告的字节 0） */
    public static final int MOD_CTRL = 0x01;
    public static final int MOD_SHIFT = 0x02;
    public static final int MOD_ALT = 0x04;
    public static final int MOD_GUI = 0x08;

    public static final int K_ENTER = 0x28;
    public static final int K_ESC = 0x29;
    public static final int K_BACKSPACE = 0x2A;
    public static final int K_TAB = 0x2B;
    public static final int K_SPACE = 0x2C;
    public static final int K_CAPSLOCK = 0x39;
    public static final int K_F1 = 0x3A;
    public static final int K_F2 = 0x3B;
    public static final int K_F3 = 0x3C;
    public static final int K_F4 = 0x3D;
    public static final int K_F5 = 0x3E;
    public static final int K_F6 = 0x3F;
    public static final int K_F7 = 0x40;
    public static final int K_F8 = 0x41;
    public static final int K_F9 = 0x42;
    public static final int K_F10 = 0x43;
    public static final int K_F11 = 0x44;
    public static final int K_F12 = 0x45;
    public static final int K_PRTSCN = 0x46;
    public static final int K_SCROLLLOCK = 0x47;
    public static final int K_PAUSE = 0x48;
    public static final int K_INSERT = 0x49;
    public static final int K_HOME = 0x4A;
    public static final int K_PGUP = 0x4B;
    public static final int K_DELETE = 0x4C;
    public static final int K_END = 0x4D;
    public static final int K_PGDN = 0x4E;
    public static final int K_RIGHT = 0x4F;
    public static final int K_LEFT = 0x50;
    public static final int K_DOWN = 0x51;
    public static final int K_UP = 0x52;
    public static final int K_MENUKEY = 0x65;
    public static final int K_LCTRL = 0xE0;
    public static final int K_LSHIFT = 0xE1;
    public static final int K_LALT = 0xE2;
    public static final int K_LGUI = 0xE3;

    /** F1~F12 统一取法 */
    public static int fkey(int n) {
        return n < 1 || n > 12 ? K_F1 : K_F1 + (n - 1);
    }

    /** 消费类用法（多媒体/系统） */
    public static final int C_POWER = 0x30;
    public static final int C_VOL_UP = 0xE9;
    public static final int C_VOL_DN = 0xEA;
    public static final int C_MUTE = 0xE2;
    public static final int C_PLAY = 0xCD;
    public static final int C_STOP = 0xB7;
    public static final int C_NEXT = 0xB5;
    public static final int C_PREV = 0xB6;
    public static final int C_FFWD = 0xB3;
    public static final int C_REW = 0xB4;
    public static final int C_HOME = 0x223;
    public static final int C_BACK = 0x224;
    public static final int C_FORWARD = 0x225;
    public static final int C_MENU = 0x40;
    public static final int C_SEARCH = 0x221;
    public static final int C_BRIGHT_UP = 0x6F;
    public static final int C_BRIGHT_DN = 0x70;

    private KeyMap() {}

    /** @return {usage, mods}，不可映射时返回 null */
    public static int[] fromChar(char c) {
        if (c >= 'a' && c <= 'z') return new int[]{0x04 + (c - 'a'), 0};
        if (c >= 'A' && c <= 'Z') return new int[]{0x04 + (c - 'A'), MOD_SHIFT};
        if (c >= '1' && c <= '9') return new int[]{0x1E + (c - '1'), 0};
        switch (c) {
            case '0': return new int[]{0x27, 0};
            case ' ': return new int[]{K_SPACE, 0};
            case '\n': return new int[]{K_ENTER, 0};
            case '\t': return new int[]{K_TAB, 0};
            case '\b': return new int[]{K_BACKSPACE, 0};
            case '!': return new int[]{0x1E, MOD_SHIFT};
            case '@': return new int[]{0x1F, MOD_SHIFT};
            case '#': return new int[]{0x20, MOD_SHIFT};
            case '$': return new int[]{0x21, MOD_SHIFT};
            case '%': return new int[]{0x22, MOD_SHIFT};
            case '^': return new int[]{0x23, MOD_SHIFT};
            case '&': return new int[]{0x24, MOD_SHIFT};
            case '*': return new int[]{0x25, MOD_SHIFT};
            case '(': return new int[]{0x26, MOD_SHIFT};
            case ')': return new int[]{0x27, MOD_SHIFT};
            case '-': return new int[]{0x2D, 0};
            case '_': return new int[]{0x2D, MOD_SHIFT};
            case '=': return new int[]{0x2E, 0};
            case '+': return new int[]{0x2E, MOD_SHIFT};
            case '[': return new int[]{0x2F, 0};
            case '{': return new int[]{0x2F, MOD_SHIFT};
            case ']': return new int[]{0x30, 0};
            case '}': return new int[]{0x30, MOD_SHIFT};
            case '\\': return new int[]{0x31, 0};
            case '|': return new int[]{0x31, MOD_SHIFT};
            case ';': return new int[]{0x33, 0};
            case ':': return new int[]{0x33, MOD_SHIFT};
            case '\'': return new int[]{0x34, 0};
            case '"': return new int[]{0x34, MOD_SHIFT};
            case '`': return new int[]{0x35, 0};
            case '~': return new int[]{0x35, MOD_SHIFT};
            case ',': return new int[]{0x36, 0};
            case '<': return new int[]{0x36, MOD_SHIFT};
            case '.': return new int[]{0x37, 0};
            case '>': return new int[]{0x37, MOD_SHIFT};
            case '/': return new int[]{0x38, 0};
            case '?': return new int[]{0x38, MOD_SHIFT};
            default: return null;
        }
    }
}
