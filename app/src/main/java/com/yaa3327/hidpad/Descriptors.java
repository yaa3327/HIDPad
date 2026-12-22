package com.yaa3327.hidpad;

/**
 * HID 报告描述符：一个复合设备，内含四个 Report ID
 *   ID 1 —— 鼠标（5 键 + X/Y 相对位移 + 滚轮）
 *   ID 2 —— 键盘（8 位修饰键 + 6 键翻转）
 *   ID 3 —— 多媒体/消费类控制（16 位 usage）
 *   ID 4 —— 手柄（16 位按钮 + 十字键 + 左右摇杆 + Z/Rz 两个扳机轴）
 *
 * 手柄段只声明 Z/Rz 两个扳机轴，报文固定 9 字节；描述符不再随模式变化，
 * 换模式只影响按钮位顺序，不需要重连蓝牙。
 */
public final class Descriptors {

    public static final int ID_MOUSE = 1;
    public static final int ID_KEYBOARD = 2;
    public static final int ID_CONSUMER = 3;
    public static final int ID_GAMEPAD = 4;

    public static final int LEN_MOUSE = 4;
    public static final int LEN_KEYBOARD = 8;
    public static final int LEN_CONSUMER = 2;
    /** 手柄一包：2 按钮 + 1 十字键 + 4 个摇杆轴 + 2 个扳机轴 = 9 字节 */
    public static final int LEN_GAMEPAD = 9;

    private Descriptors() {}

    /** 鼠标 + 键盘 + 多媒体，两种手柄模式共用 */
    private static final int[] BASE = {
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
            0xC0                    // End Collection
    };

    /**
     * 手柄段。扳机用 Generic Desktop 页的 Z / Rz —— Linux 内核对上 ABS_Z / ABS_RZ，拿到连续行程。
     * 曾经试过在同一段里再挂 Simulation 页的 Brake / Accelerator（共 4 个轴、报文 11 字节），
     * 但描述符一长到 254 字节，手机蓝牙栈拼 HIDDescriptorList 时内层序列长度写错，
     * 平板 BlueZ 解析失败（Missing or invalid HIDDescriptorList），整条 HID 记录被丢弃，
     * 鼠标键盘手柄全废。所以维持 9 字节、只留 Z/Rz 这一套。
     */
    private static int[] gamepadSection() {
        int[] head = {
                0x05, 0x01,             // Usage Page (Generic Desktop)
                0x09, 0x05,             // Usage (Game Pad)
                0xA1, 0x01,             // Collection (Application)
                0x85, ID_GAMEPAD,       //   Report ID (4)
                // 16 个按钮声明满两位（1-8 一段、9-16 一段，不带补齐位），
                // 位序由 App 按模式决定：安卓按 usage 顺序，PC 把 X/Y 对调抵消 SDL 的交换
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
                // 左摇杆 X/Y、右摇杆 Rx/Ry，8 位无符号 0..255，中位 128
                0x05, 0x01,             //   Usage Page (Generic Desktop)
                0x09, 0x30,             //   Usage (X)   左摇杆横
                0x09, 0x31,             //   Usage (Y)   左摇杆纵
                0x09, 0x33,             //   Usage (Rx)  右摇杆横
                0x09, 0x34,             //   Usage (Ry)  右摇杆纵
                0x15, 0x00,             //   Logical Minimum (0)
                0x25, 0xFF,             //   Logical Maximum (255)
                0x75, 0x08,             //   Report Size (8)
                0x95, 0x04,             //   Report Count (4)
                0x81, 0x02              //   Input (Data,Var,Abs)
        };
        // 2 个扳机轴：0 为松开、255 为到底
        int[] trig = {
                0x05, 0x01,             //   Usage Page (Generic Desktop)
                0x09, 0x32,             //   Usage (Z)   左扳机
                0x09, 0x35,             //   Usage (Rz)  右扳机
                0x15, 0x00,             //   Logical Minimum (0)
                0x25, 0xFF,             //   Logical Maximum (255)
                0x75, 0x08,             //   Report Size (8)
                0x95, 0x02,             //   Report Count (2)
                0x81, 0x02              //   Input (Data,Var,Abs)
        };
        int[] tail = {
                0xC0                    // End Collection
        };
        int[] out = new int[head.length + trig.length + tail.length];
        System.arraycopy(head, 0, out, 0, head.length);
        System.arraycopy(trig, 0, out, head.length, trig.length);
        System.arraycopy(tail, 0, out, head.length + trig.length, tail.length);
        return out;
    }

    private static byte[] cache;

    /** 描述符只有一套，不再随模式变 */
    public static synchronized byte[] combo() {
        if (cache != null) return cache;
        int[] pad = gamepadSection();
        int[] all = new int[BASE.length + pad.length];
        System.arraycopy(BASE, 0, all, 0, BASE.length);
        System.arraycopy(pad, 0, all, BASE.length, pad.length);
        byte[] c = new byte[all.length];
        for (int i = 0; i < all.length; i++) {
            c[i] = (byte) all[i];
        }
        cache = c;
        return c;
    }
}
