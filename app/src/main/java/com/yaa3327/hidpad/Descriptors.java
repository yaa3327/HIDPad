package com.yaa3327.hidpad;

/**
 * HID 报告描述符：一个复合设备，内含三个 Report ID
 *   ID 1 —— 鼠标（5 键 + X/Y 相对位移 + 滚轮）
 *   ID 2 —— 键盘（8 位修饰键 + 6 键翻转）
 *   ID 3 —— 多媒体/消费类控制（16 位 usage）
 */
public final class Descriptors {

    public static final int ID_MOUSE = 1;
    public static final int ID_KEYBOARD = 2;
    public static final int ID_CONSUMER = 3;
    public static final int ID_GAMEPAD = 4;

    public static final int LEN_MOUSE = 4;
    public static final int LEN_KEYBOARD = 8;
    public static final int LEN_CONSUMER = 2;
    /** 手柄一包：2 字节按钮 + 1 字节十字键 + 6 轴（左X 左Y LT 右X 右Y RT） */
    public static final int LEN_GAMEPAD = 9;

    private Descriptors() {}

    private static final int[] COMBO = {
            // ---------- 鼠标 ----------
            0x05, 0x01,             // Usage Page (Generic Desktop)
            0x09, 0x02,             // Usage (Mouse)
            0xA1, 0x01,             // Collection (Application)
            0x85, ID_MOUSE,         //   Report ID (1)
            0x09, 0x01,             //   Usage (Pointer)
            0xA1, 0x00,             //   Collection (Physical)
            0x05, 0x09,             //     Usage Page (Button)
            0x19, 0x01,             //     Usage Minimum (1)
            0x29, 0x05,             //     Usage Maximum (5)
            0x15, 0x00,             //     Logical Minimum (0)
            0x25, 0x01,             //     Logical Maximum (1)
            0x95, 0x05,             //     Report Count (5)
            0x75, 0x01,             //     Report Size (1)
            0x81, 0x02,             //     Input (Data,Var,Abs)
            0x95, 0x01,             //     Report Count (1)
            0x75, 0x03,             //     Report Size (3)
            0x81, 0x03,             //     Input (Const,Var,Abs) 补齐位
            0x05, 0x01,             //     Usage Page (Generic Desktop)
            0x09, 0x30,             //     Usage (X)
            0x09, 0x31,             //     Usage (Y)
            0x09, 0x38,             //     Usage (Wheel)
            0x15, 0x81,             //     Logical Minimum (-127)
            0x25, 0x7F,             //     Logical Maximum (127)
            0x75, 0x08,             //     Report Size (8)
            0x95, 0x03,             //     Report Count (3)
            0x81, 0x06,             //     Input (Data,Var,Rel)
            0xC0,                   //   End Collection
            0xC0,                   // End Collection

            // ---------- 键盘 ----------
            0x05, 0x01,             // Usage Page (Generic Desktop)
            0x09, 0x06,             // Usage (Keyboard)
            0xA1, 0x01,             // Collection (Application)
            0x85, ID_KEYBOARD,      //   Report ID (2)
            0x05, 0x07,             //   Usage Page (Keyboard/Keypad)
            0x19, 0xE0,             //   Usage Minimum (224)
            0x29, 0xE7,             //   Usage Maximum (231)
            0x15, 0x00,             //   Logical Minimum (0)
            0x25, 0x01,             //   Logical Maximum (1)
            0x95, 0x08,             //   Report Count (8)
            0x75, 0x01,             //   Report Size (1)
            0x81, 0x02,             //   Input (Data,Var,Abs) 修饰键
            0x95, 0x01,             //   Report Count (1)
            0x75, 0x08,             //   Report Size (8)
            0x81, 0x01,             //   Input (Const) 保留字节
            0x95, 0x06,             //   Report Count (6)
            0x75, 0x08,             //   Report Size (8)
            0x15, 0x00,             //   Logical Minimum (0)
            0x25, 0x65,             //   Logical Maximum (101)
            0x05, 0x07,             //   Usage Page (Keyboard/Keypad)
            0x19, 0x00,             //   Usage Minimum (0)
            0x29, 0x65,             //   Usage Maximum (101)
            0x81, 0x00,             //   Input (Data,Array)
            // ---- 键盘 LED 输出（主机写过来：Num / Caps / Scroll / Compose / Kana）----
            0x05, 0x08,             //   Usage Page (LED)
            0x19, 0x01,             //   Usage Minimum (Num Lock)
            0x29, 0x05,             //   Usage Maximum (Kana)
            0x95, 0x05,             //   Report Count (5)
            0x75, 0x01,             //   Report Size (1)
            0x91, 0x02,             //   Output (Data,Var,Abs)
            0x95, 0x01,             //   Report Count (1)
            0x75, 0x03,             //   Report Size (3)
            0x91, 0x01,             //   Output (Const) 补齐位
            0xC0,                   // End Collection

            // ---------- 多媒体 / 消费类 ----------
            0x05, 0x0C,             // Usage Page (Consumer)
            0x09, 0x01,             // Usage (Consumer Control)
            0xA1, 0x01,             // Collection (Application)
            0x85, ID_CONSUMER,      //   Report ID (3)
            0x15, 0x00,             //   Logical Minimum (0)
            0x26, 0xFF, 0x03,       //   Logical Maximum (1023)
            0x19, 0x00,             //   Usage Minimum (0)
            0x2A, 0xFF, 0x03,       //   Usage Maximum (1023)
            0x75, 0x10,             //   Report Size (16)
            0x95, 0x01,             //   Report Count (1)
            0x81, 0x00,             //   Input (Data,Array,Abs)
            0xC0,                   // End Collection

            // ---------- 游戏手柄 ----------
            0x05, 0x01,             // Usage Page (Generic Desktop)
            0x09, 0x05,             // Usage (Game Pad)
            0xA1, 0x01,             // Collection (Application)
            0x85, ID_GAMEPAD,       //   Report ID (4)
            // 11 个按钮：A B X Y LB RB Back Start L3 R3 Guide
            0x05, 0x09,             //   Usage Page (Button)
            0x19, 0x01,             //   Usage Minimum (1)
            0x29, 0x0B,             //   Usage Maximum (11)
            0x15, 0x00,             //   Logical Minimum (0)
            0x25, 0x01,             //   Logical Maximum (1)
            0x75, 0x01,             //   Report Size (1)
            0x95, 0x0B,             //   Report Count (11)
            0x81, 0x02,             //   Input (Data,Var,Abs)
            0x95, 0x01,             //   Report Count (1)
            0x75, 0x05,             //   Report Size (5)
            0x81, 0x03,             //   Input (Const) 补齐 16 位
            // 十字键（Hat switch，0-7，15=松开）
            0x05, 0x01,             //   Usage Page (Generic Desktop)
            0x09, 0x39,             //   Usage (Hat switch)
            0x15, 0x00,             //   Logical Minimum (0)
            0x25, 0x07,             //   Logical Maximum (7)
            0x35, 0x00,             //   Physical Minimum (0)
            0x46, 0x3B, 0x01,       //   Physical Maximum (315)
            0x65, 0x14,             //   Unit (Eng Rot: degrees)
            0x75, 0x04,             //   Report Size (4)
            0x95, 0x01,             //   Report Count (1)
            0x81, 0x42,             //   Input (Data,Var,Abs,Null state)
            0x65, 0x00,             //   Unit (None)
            0x95, 0x01,             //   Report Count (1)
            0x75, 0x04,             //   Report Size (4)
            0x81, 0x03,             //   Input (Const) 补齐 8 位
            // 四个轴：左摇杆 X/Y，右摇杆 Z/Rz
            0x05, 0x01,             //   Usage Page (Generic Desktop)
            0x09, 0x30,             //   Usage (X)
            0x09, 0x31,             //   Usage (Y)
            0x09, 0x32,             //   Usage (Z)
            0x09, 0x35,             //   Usage (Rz)
            0x15, 0x00,             //   Logical Minimum (0)
            0x26, 0xFF, 0x00,       //   Logical Maximum (255)
            0x75, 0x08,             //   Report Size (8)
            0x95, 0x04,             //   Report Count (4)
            0x81, 0x02,             //   Input (Data,Var,Abs)
            0xC0                    // End Collection
    };

    private static byte[] cache;

    public static byte[] combo() {
        if (cache == null) {
            byte[] out = new byte[COMBO.length];
            for (int i = 0; i < COMBO.length; i++) {
                out[i] = (byte) COMBO[i];
            }
            cache = out;
        }
        return cache;
    }
}
