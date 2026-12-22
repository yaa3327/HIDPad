package com.yaa3327.hidpad;

import android.bluetooth.BluetoothDevice;

/**
 * 传输层抽象：BLE HOGP 与经典蓝牙 HID 各实现一份。
 * HidController 只负责上报节拍、位移累积和状态分发，具体走哪条链路由这里决定。
 */
public interface Transport {

    interface Callback {
        void onReady();

        void onConnected(BluetoothDevice d);

        void onDisconnected();

        void onError(String msg);
    }

    /**
     * 主机下发给设备的状态（HID 唯一反方向的几条通路）：
     * 键盘 LED、协议模式、休眠标志，以及链路层能拿到的 MTU / PHY / 加密。
     *
     * @param leds     bit0 Num Lock、bit1 Caps Lock、bit2 Scroll Lock
     * @param protocol 0 = Boot 协议，1 = Report 协议
     * @param suspended 主机写了 Control Point Suspend
     * @param mtu      有效 MTU，未知填 0
     * @param phy      "1M" / "2M" / "Coded"，未知填 null
     * @param bonded   链路已绑定加密
     */
    interface HostListener {
        void onHost(int leds, int protocol, boolean suspended, int mtu, String phy, boolean bonded);
    }

    void setHostListener(HostListener l);

    boolean start();

    void stop();

    boolean isConnected();

    BluetoothDevice getDevice();

    void connect(BluetoothDevice d);

    void disconnect();

    /** 发一个 input report；返回 false 表示链路忙，调用方应保留数据下一拍重试 */
    boolean send(int reportId, byte[] data);
}
