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
    /** 手柄一包：2 按钮 + 1 十字键 + 4 个 16 位摇杆轴 + 2 个 16 位扳机轴 = 15 字节 */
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
            // 16 个按钮，顺序按 Android 的 Button 页语义（1=A 2=B 3=C 4=X 5=Y 6=Z
            // 7=L1 8=R1 9=L2 10=R2 11=SELECT 12=START 13=MODE 14=THUMBL 15=THUMBR）。
            // 这里声明满 16 位（正好两个整字节，不带补齐位）：先是 1-8 一段，
            // 再是 9-16 一段，避免主机对「15 位 + 1 位补齐」这种非整字节段解析出错
            0x05, 0x09,             //   Usage Page (Button)
            0x19, 0x01,             //   Usage Minimum (1)
            0x29, 0x08,             //   Usage Maximum (8)
            0x15, 0x00,             //   Logical Minimum (0)
            0x25, 0x01,             //   Logical Maximum (1)
            0x75, 0x01,             //   Report Size (1)
            0x95, 0x08,             //   Report Count (8)
            0x81, 0x02,             //   Input (Data,Var,Abs) 第 1 字节：按钮 1-8
            0x19, 0x09,             //   Usage Minimum (9)
            0x29, 0x10,             //   Usage Maximum (16)
            0x15, 0x00,             //   Logical Minimum (0)
            0x25, 0x01,             //   Logical Maximum (1)
            0x75, 0x01,             //   Report Size (1)
            0x95, 0x08,             //   Report Count (8)
            0x81, 0x02,             //   Input (Data,Var,Abs) 第 2 字节：按钮 9-16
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
            // 六个轴，照安卓标准手柄剖面排：左摇杆 X/Y、右摇杆 Rx/Ry，
            // 扳机用 Brake/Gas（不是 Z/Rz）。安卓的 kl 里右摇杆就是 Rx/Ry，
            // Z/Rz 会落到 AXIS_Z/AXIS_RZ 被当成右摇杆，扳机必须走 BRAKE/GAS
            // 才会被映射成 AXIS_LTRIGGER/AXIS_RTRIGGER。全部 8 位无符号 0..255，
            // 摇杆中位 128，扳机 0 为松开
            0x05, 0x01,             //   Usage Page (Generic Desktop)
            0x09, 0x30,             //   Usage (X)   左摇杆横
            0x09, 0x31,             //   Usage (Y)   左摇杆纵
            0x09, 0x33,             //   Usage (Rx)  右摇杆横
            0x09, 0x34,             //   Usage (Ry)  右摇杆纵
            0x15, 0x00,             //   Logical Minimum (0)
            0x25, 0xFF,             //   Logical Maximum (255)
            0x75, 0x08,             //   Report Size (8)
            0x95, 0x04,             //   Report Count (4)
            0x81, 0x02,             //   Input (Data,Var,Abs)
            0x09, 0xC4,             //   Usage (Brake) 左扳机 LT
            0x09, 0xC5,             //   Usage (Gas)   右扳机 RT
            0x15, 0x00,             //   Logical Minimum (0)
            0x25, 0xFF,             //   Logical Maximum (255)
            0x75, 0x08,             //   Report Size (8)
            0x95, 0x02,             //   Report Count (2)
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
