package com.yaa3327.hidpad;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattServer;
import android.bluetooth.BluetoothGattServerCallback;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.BluetoothStatusCodes;
import android.bluetooth.le.AdvertiseCallback;
import android.bluetooth.le.AdvertiseData;
import android.bluetooth.le.AdvertiseSettings;
import android.bluetooth.le.BluetoothLeAdvertiser;
import android.content.Context;
import android.os.Build;
import android.os.ParcelUuid;
import android.util.Log;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * BLE HID over GATT（HOGP）：手机当 peripheral 广播 HID 服务，主机当 central 自动识别成
 * 鼠标 + 键盘 + 多媒体键。相比经典蓝牙 HID，BLE 的连接间隔可由主机压到 11~15ms，
 * 光标上报才能跟上 60Hz 屏幕。
 */
public class BleHid implements Transport {

    private static final String TAG = "HidPadBle";

    private static UUID u(String s) {
        return UUID.fromString(s);
    }

    static final UUID SVC_HID = u("00001812-0000-1000-8000-00805f9b34fb");
    static final UUID CH_INFO = u("00002a4a-0000-1000-8000-00805f9b34fb");
    static final UUID CH_MAP = u("00002a4b-0000-1000-8000-00805f9b34fb");
    static final UUID CH_CTRL = u("00002a4c-0000-1000-8000-00805f9b34fb");
    static final UUID CH_REPORT = u("00002a4d-0000-1000-8000-00805f9b34fb");
    static final UUID CH_PROTO = u("00002a4e-0000-1000-8000-00805f9b34fb");
    static final UUID D_REPORT_REF = u("00002908-0000-1000-8000-00805f9b34fb");
    static final UUID D_CCCD = u("00002902-0000-1000-8000-00805f9b34fb");

    private final Context ctx;
    private final Transport.Callback cb;

    private BluetoothGattServer server;
    private BluetoothLeAdvertiser advertiser;
    private BluetoothGattCharacteristic chMouse, chKeyboard, chConsumer, chGamepad, chKbOut;
    private BluetoothDevice device;
    private final Set<BluetoothDevice> subscribed = new HashSet<>();
    private boolean advertising;
    private boolean advStarting;

    // ---- 主机下发过来的状态 ----
    private volatile Transport.HostListener hostListener;
    private int leds;                 // bit0 Num, bit1 Caps, bit2 Scroll
    private int protocol = 1;         // 0 Boot, 1 Report
    private boolean suspended;
    private int mtu;
    private String phy;
    private boolean bonded;

    public BleHid(Context ctx, Transport.Callback cb) {
        this.ctx = ctx.getApplicationContext();
        this.cb = cb;
    }

    // ------------------------------------------------------------------ 启停

    @SuppressLint("MissingPermission")
    @Override
    public boolean start() {
        BluetoothManager bm = (BluetoothManager) ctx.getSystemService(Context.BLUETOOTH_SERVICE);
        if (bm == null) {
            cb.onError("本机不支持蓝牙外设模式");
            return false;
        }
        if (server == null) {
            server = bm.openGattServer(ctx, serverCb);
            if (server == null) {
                cb.onError("无法创建蓝牙 HID 服务");
                return false;
            }
            if (!server.addService(buildService())) {
                cb.onError("注册 HID 服务失败，请关闭再打开蓝牙后重试");
                return false;
            }
        } else {
            startAdvertising();
        }
        return true;
    }

    @SuppressLint("MissingPermission")
    @Override
    public void stop() {
        stopAdvertising();
        if (server != null) {
            Set<BluetoothDevice> targets = new HashSet<>(subscribed);
            if (device != null) targets.add(device);
            for (BluetoothDevice d : targets) {
                try {
                    server.cancelConnection(d);
                } catch (Exception ignored) {
                }
            }
            subscribed.clear();
            try {
                server.clearServices();
                server.close();
            } catch (Exception ignored) {
            }
            server = null;
        }
        device = null;
    }

    @Override
    public boolean isConnected() {
        return device != null;
    }

    @Override
    public BluetoothDevice getDevice() {
        return device;
    }

    // ------------------------------------------------------------------ GATT 结构

    private BluetoothGattService buildService() {
        BluetoothGattService svc = new BluetoothGattService(SVC_HID,
                BluetoothGattService.SERVICE_TYPE_PRIMARY);

        // HID Information：bcdHID 1.11、country 0、flags 0x02（normally connectable）
        BluetoothGattCharacteristic info = new BluetoothGattCharacteristic(CH_INFO,
                BluetoothGattCharacteristic.PROPERTY_READ,
                BluetoothGattCharacteristic.PERMISSION_READ);
        info.setValue(new byte[]{0x11, 0x01, 0x00, 0x02});
        svc.addCharacteristic(info);

        // Report Map：和经典蓝牙共用同一份描述符
        BluetoothGattCharacteristic map = new BluetoothGattCharacteristic(CH_MAP,
                BluetoothGattCharacteristic.PROPERTY_READ,
                BluetoothGattCharacteristic.PERMISSION_READ);
        map.setValue(Descriptors.combo());
        svc.addCharacteristic(map);

        // HID Control Point
        BluetoothGattCharacteristic ctrl = new BluetoothGattCharacteristic(CH_CTRL,
                BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE,
                BluetoothGattCharacteristic.PERMISSION_WRITE);
        svc.addCharacteristic(ctrl);

        // Protocol Mode：0x01 = Report Protocol
        BluetoothGattCharacteristic proto = new BluetoothGattCharacteristic(CH_PROTO,
                BluetoothGattCharacteristic.PROPERTY_READ | BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE,
                BluetoothGattCharacteristic.PERMISSION_READ | BluetoothGattCharacteristic.PERMISSION_WRITE);
        proto.setValue(new byte[]{0x01});
        svc.addCharacteristic(proto);

        chMouse = reportCharacteristic(Descriptors.ID_MOUSE);
        chKeyboard = reportCharacteristic(Descriptors.ID_KEYBOARD);
        chConsumer = reportCharacteristic(Descriptors.ID_CONSUMER);
            chGamepad = reportCharacteristic(Descriptors.ID_GAMEPAD);
        svc.addCharacteristic(chMouse);
        svc.addCharacteristic(chKeyboard);
        svc.addCharacteristic(chConsumer);
            svc.addCharacteristic(chGamepad);
        // 键盘 LED 的 Output Report：主机通过它把大写字幕灯状态写下来
        chKbOut = outputReportCharacteristic(Descriptors.ID_KEYBOARD);
        svc.addCharacteristic(chKbOut);

        return svc;
    }

    /** 主机写进来的 Output Report（键盘 LED） */
    private BluetoothGattCharacteristic outputReportCharacteristic(int reportId) {
        BluetoothGattCharacteristic ch = new BluetoothGattCharacteristic(CH_REPORT,
                BluetoothGattCharacteristic.PROPERTY_READ
                        | BluetoothGattCharacteristic.PROPERTY_WRITE
                        | BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE,
                BluetoothGattCharacteristic.PERMISSION_READ | BluetoothGattCharacteristic.PERMISSION_WRITE);
        ch.setValue(new byte[]{0});
        BluetoothGattDescriptor ref = new BluetoothGattDescriptor(D_REPORT_REF,
                BluetoothGattDescriptor.PERMISSION_READ);
        ref.setValue(new byte[]{(byte) reportId, 0x02});
        ch.addDescriptor(ref);
        return ch;
    }

    private BluetoothGattCharacteristic reportCharacteristic(int reportId) {
        BluetoothGattCharacteristic ch = new BluetoothGattCharacteristic(CH_REPORT,
                BluetoothGattCharacteristic.PROPERTY_READ | BluetoothGattCharacteristic.PROPERTY_NOTIFY,
                BluetoothGattCharacteristic.PERMISSION_READ);
        ch.addDescriptor(new BluetoothGattDescriptor(D_REPORT_REF,
                BluetoothGattDescriptor.PERMISSION_READ));
        BluetoothGattDescriptor ref = ch.getDescriptor(D_REPORT_REF);
        if (ref != null) ref.setValue(new byte[]{(byte) reportId, 0x01});
        ch.addDescriptor(new BluetoothGattDescriptor(D_CCCD,
                BluetoothGattDescriptor.PERMISSION_READ | BluetoothGattDescriptor.PERMISSION_WRITE));
        return ch;
    }

    // ------------------------------------------------------------------ 广播

    @SuppressLint("MissingPermission")
    private void startAdvertising() {
        if (advertising || advStarting) {
            cb.onReady();
            return;
        }
        advStarting = true;
        BluetoothManager bm = (BluetoothManager) ctx.getSystemService(Context.BLUETOOTH_SERVICE);
        if (bm == null || bm.getAdapter() == null) {
            advStarting = false;
            cb.onError("蓝牙不可用");
            return;
        }
        advertiser = bm.getAdapter().getBluetoothLeAdvertiser();
        if (advertiser == null) {
            advStarting = false;
            cb.onError("本机不支持 BLE 广播，无法作为无线输入设备");
            return;
        }
        AdvertiseSettings settings = new AdvertiseSettings.Builder()
                .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
                .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH)
                .setConnectable(true)
                .setTimeout(0)
                .build();
        AdvertiseData data = new AdvertiseData.Builder()
                .setIncludeDeviceName(true)
                .addServiceUuid(new ParcelUuid(SVC_HID))
                .build();
        try {
            advertiser.startAdvertising(settings, data, advCallback);
        } catch (Exception e) {
            cb.onError("广播失败：" + e.getMessage());
        }
    }

    @SuppressLint("MissingPermission")
    private void stopAdvertising() {
        advStarting = false;
        if (advertiser != null) {
            try {
                advertiser.stopAdvertising(advCallback);
            } catch (Exception ignored) {
            }
        }
        advertising = false;
    }

    private final AdvertiseCallback advCallback = new AdvertiseCallback() {
        @Override
        public void onStartSuccess(AdvertiseSettings settingsInEffect) {
            advertising = true;
            advStarting = false;
            cb.onReady();
        }

        @Override
        public void onStartFailure(int errorCode) {
            advertising = false;
            advStarting = false;
            Log.w(TAG, "advertise failed " + errorCode);
            cb.onError("BLE 广播被系统拒绝（" + errorCode + "），请确认蓝牙已开启");
        }
    };

    // ------------------------------------------------------------------ 连接

    @SuppressLint("MissingPermission")
    @Override
    public void connect(BluetoothDevice d) {
        if (server == null || d == null) return;
        try {
            server.connect(d, false);
        } catch (Exception e) {
            cb.onError("发起连接失败：" + e.getMessage());
        }
    }

    @SuppressLint("MissingPermission")
    @Override
    public void disconnect() {
        if (server == null || device == null) return;
        try {
            server.cancelConnection(device);
        } catch (Exception ignored) {
        }
        device = null;
    }

    // ------------------------------------------------------------------ 发送

    /** 发一个 input report；返回 false 表示链路忙，调用方应保留位移下一拍重试 */
    @SuppressLint("MissingPermission")
    @Override
    public boolean send(int reportId, byte[] data) {
        BluetoothGattCharacteristic ch = reportId == Descriptors.ID_MOUSE ? chMouse
                : reportId == Descriptors.ID_KEYBOARD ? chKeyboard
                : reportId == Descriptors.ID_CONSUMER ? chConsumer
        : reportId == Descriptors.ID_GAMEPAD ? chGamepad : null;
        if (ch == null || server == null || device == null) return false;
        if (!subscribed.contains(device)) return false;
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                return server.notifyCharacteristicChanged(device, ch, false, data)
                        == BluetoothStatusCodes.SUCCESS;
            }
            ch.setValue(data);
            return server.notifyCharacteristicChanged(device, ch, false);
        } catch (Exception e) {
            Log.w(TAG, "notify", e);
            return false;
        }
    }

    // ------------------------------------------------------------------ 主机状态

    @Override
    public void setHostListener(Transport.HostListener l) {
        hostListener = l;
        pushHost();
    }

    private void pushHost() {
        Transport.HostListener l = hostListener;
        if (l != null) l.onHost(leds, protocol, suspended, mtu, phy, bonded);
    }

    private static String phyName(int p) {
        switch (p) {
            case 1:
                return "1M";
            case 2:
                return "2M";
            case 3:
                return "Coded";
            default:
                return null;
        }
    }

    // ------------------------------------------------------------------ 回调

    private final BluetoothGattServerCallback serverCb = new BluetoothGattServerCallback() {
        @Override
        public void onServiceAdded(int status, BluetoothGattService service) {
            if (status == BluetoothGatt.GATT_SUCCESS) startAdvertising();
            else cb.onError("HID 服务注册失败（" + status + "）");
        }

        @Override
        public void onConnectionStateChange(BluetoothDevice d, int status, int newState) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                device = d;
                bonded = d != null && d.getBondState() == BluetoothDevice.BOND_BONDED;
                pushHost();
                cb.onConnected(d);
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                subscribed.remove(d);
                if (d != null && d.equals(device)) {
                    device = null;
                    bonded = false;
                    suspended = false;
                    pushHost();
                    cb.onDisconnected();
                }
            }
        }

        @Override
        public void onMtuChanged(BluetoothDevice d, int m) {
            mtu = m;
            pushHost();
        }

        @android.annotation.TargetApi(Build.VERSION_CODES.TIRAMISU)
        @Override
        public void onPhyUpdate(BluetoothDevice d, int txPhy, int rxPhy, int status) {
            phy = phyName(rxPhy != 0 ? rxPhy : txPhy);
            pushHost();
        }

        @Override
        public void onCharacteristicReadRequest(BluetoothDevice d, int requestId, int offset,
                                                BluetoothGattCharacteristic ch) {
            if (server == null) return;
            byte[] value = ch.getValue();
            if (value == null) value = new byte[0];
            if (offset > value.length) {
                server.sendResponse(d, requestId, BluetoothGatt.GATT_INVALID_OFFSET, offset, null);
                return;
            }
            byte[] out = new byte[value.length - offset];
            System.arraycopy(value, offset, out, 0, out.length);
            server.sendResponse(d, requestId, BluetoothGatt.GATT_SUCCESS, offset, out);
        }

        @Override
        public void onCharacteristicWriteRequest(BluetoothDevice d, int requestId,
                                                 BluetoothGattCharacteristic ch, boolean preparedWrite,
                                                 boolean responseNeeded, int offset, byte[] value) {
            if (server == null) return;
            if (!preparedWrite && value != null && value.length > 0) {
                if (CH_CTRL.equals(ch.getUuid())) {
                    // 0x00 = Suspend（主机要睡了），0x01 = Exit Suspend
                    suspended = value[0] == 0x00;
                    pushHost();
                } else if (CH_PROTO.equals(ch.getUuid())) {
                    // 0x00 = Boot 协议，0x01 = Report 协议
                    protocol = value[0] == 0x00 ? 0 : 1;
                    ch.setValue(new byte[]{value[0]});
                    pushHost();
                } else if (CH_REPORT.equals(ch.getUuid())) {
                    BluetoothGattDescriptor ref = ch.getDescriptor(D_REPORT_REF);
                    byte[] rv = ref == null ? null : ref.getValue();
                    if (rv != null && rv.length > 1 && rv[1] == 0x02) {
                        // 键盘 LED：bit0 Num、bit1 Caps、bit2 Scroll
                        leds = value[0] & 0x07;
                        ch.setValue(new byte[]{value[0]});
                        pushHost();
                    }
                }
            }
            if (preparedWrite) {
                server.sendResponse(d, requestId, BluetoothGatt.GATT_SUCCESS, offset, value);
                return;
            }
            if (responseNeeded) {
                server.sendResponse(d, requestId, BluetoothGatt.GATT_SUCCESS, offset, value);
            }
        }

        @Override
        public void onDescriptorReadRequest(BluetoothDevice d, int requestId, int offset,
                                            BluetoothGattDescriptor desc) {
            if (server == null) return;
            byte[] value = desc.getValue();
            if (value == null) value = new byte[0];
            server.sendResponse(d, requestId, BluetoothGatt.GATT_SUCCESS, offset, value);
        }

        @Override
        public void onDescriptorWriteRequest(BluetoothDevice d, int requestId,
                                             BluetoothGattDescriptor desc, boolean preparedWrite,
                                             boolean responseNeeded, int offset, byte[] value) {
            if (server == null) return;
            desc.setValue(value);
            boolean enable = value != null && value.length >= 2
                    && (value[0] == 0x01 || value[0] == 0x02);
            if (D_CCCD.equals(desc.getUuid())) {
                if (enable) subscribed.add(d);
                else subscribed.remove(d);
            }
            if (responseNeeded) {
                server.sendResponse(d, requestId, BluetoothGatt.GATT_SUCCESS, offset, value);
            }
        }
    };
}
