package com.yaa3327.hidpad;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothHidDevice;
import android.bluetooth.BluetoothHidDeviceAppSdpSettings;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.util.List;
import java.util.Set;

/**
 * 经典蓝牙 HID（BR/EDR）：走 BluetoothHidDevice，兼容不支持 BLE 外设的老主机。
 * 该链路的上报周期由主机调度（常见 35~40ms 一轮），光标会比 BLE 顿一些，
 * 所以作为兼容模式保留，默认仍走 BLE HOGP。
 */
public class ClassicHid implements Transport {

    private static final String TAG = "HidPadClassic";
    private static final String PREFS = "hidpad";
    private static final String KEY_LAST_HOST = "last_host";

    private final Context ctx;
    private final Transport.Callback cb;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final SharedPreferences prefs;
    private final BluetoothAdapter adapter;

    private BluetoothHidDevice hid;
    private BluetoothDevice host;
    private boolean registered;
    private boolean registering;
    private boolean opening;
    private boolean stopping;

    // ---- 主机下发过来的状态 ----
    private volatile Transport.HostListener hostListener;
    private int leds;            // bit0 Num, bit1 Caps, bit2 Scroll
    private int protocol = 1;    // 0 Boot, 1 Report

    public ClassicHid(Context ctx, Transport.Callback cb) {
        this.ctx = ctx.getApplicationContext();
        this.cb = cb;
        this.prefs = this.ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        this.adapter = BluetoothAdapter.getDefaultAdapter();
    }

    // ------------------------------------------------------------------ 启停

    @Override
    public boolean start() {
        if (adapter == null) {
            cb.onError("本机没有蓝牙模块，无法作为输入设备");
            return false;
        }
        stopping = false;
        if (hid != null) {
            // 已注册就直接就绪；正在注册/建立代理时不重复发起，否则会二次 registerApp 互相顶掉
            if (registered) {
                cb.onReady();
            } else if (!registering && !opening) {
                doRegister(false);
            }
            return true;
        }
        if (opening) return true;
        opening = true;
        boolean ok;
        try {
            ok = adapter.getProfileProxy(ctx, proxyListener, BluetoothProfile.HID_DEVICE);
        } catch (SecurityException e) {
            ok = false;
        }
        if (!ok) {
            opening = false;
            cb.onError("无法连接系统 HID 服务，请检查蓝牙权限");
            return false;
        }
        return true;
    }

    @SuppressLint("MissingPermission")
    @Override
    public void stop() {
        stopping = true;
        if (hid != null) {
            if (registered) {
                unplugStale();
                try {
                    hid.unregisterApp();
                } catch (Exception e) {
                    Log.w(TAG, "unregisterApp", e);
                }
            }
            try {
                adapter.closeProfileProxy(BluetoothProfile.HID_DEVICE, hid);
            } catch (Exception ignored) {
            }
        }
        hid = null;
        registered = false;
        registering = false;
        opening = false;
        host = null;
    }

    @Override
    public boolean isConnected() {
        return hid != null && host != null;
    }

    @Override
    public BluetoothDevice getDevice() {
        return host;
    }

    private final BluetoothProfile.ServiceListener proxyListener = new BluetoothProfile.ServiceListener() {
        @Override
        public void onServiceConnected(int profile, BluetoothProfile proxy) {
            if (stopping) return;
            opening = false;
            hid = (BluetoothHidDevice) proxy;
            if (registered) {
                cb.onReady();
            } else if (!registering) {
                doRegister(false);
            }
        }

        @Override
        public void onServiceDisconnected(int profile) {
            opening = false;
            hid = null;
            registered = false;
            host = null;
            if (!stopping) cb.onError("蓝牙 HID 服务已断开，请点重试");
        }
    };

    /** 进程被杀或切换传输后，蓝牙栈里可能残留上一次的 HID 注册，
     *  会直接挡住 registerApp（failed because another app is registered），
     *  所以先无条件注销一次，隔一小段时间再真正注册 */
    @SuppressLint("MissingPermission")
    private void doRegister(final boolean retried) {
        if (hid == null || stopping) return;
        if (registered) {
            registering = false;
            cb.onReady();
            return;
        }
        if (registering) return;
        registering = true;
        if (!retried) {
            // 首次注册前清一次上一次进程留下的注册；已注册成功过的链路由 registered 挡住，不会走到这里
            try {
                hid.unregisterApp();
            } catch (Exception ignored) {
            }
        }
        handler.postDelayed(() -> registerNow(retried), retried ? 300 : 600);
    }

    @SuppressLint("MissingPermission")
    private void registerNow(final boolean retried) {
        if (hid == null || stopping) {
            registering = false;
            return;
        }
        if (registered) {
            registering = false;
            cb.onReady();
            return;
        }
        try {
            BluetoothHidDeviceAppSdpSettings sdp = new BluetoothHidDeviceAppSdpSettings(
                    HidController.deviceName(),
                    "Phone as BT mouse / keyboard / remote",
                    "Yaa3327",
                    BluetoothHidDevice.SUBCLASS1_COMBO,
                    Descriptors.combo());
            boolean ok;
            if (Build.VERSION.SDK_INT >= 33) {
                ok = hid.registerApp(sdp, null, null, ctx.getMainExecutor(), callback);
            } else {
                // API 28~32 只有 Handler 版本
                java.lang.reflect.Method m = BluetoothHidDevice.class.getMethod("registerApp",
                        BluetoothHidDeviceAppSdpSettings.class,
                        android.bluetooth.BluetoothHidDeviceAppQosSettings.class,
                        android.bluetooth.BluetoothHidDeviceAppQosSettings.class,
                        BluetoothHidDevice.Callback.class,
                        Handler.class);
                ok = Boolean.TRUE.equals(m.invoke(hid, sdp, null, null, callback, handler));
            }
            if (!ok) {
                // 明确被拒（多半是栈里残留的注册）：清一次再来
                registering = false;
                if (!retried) {
                    handler.postDelayed(() -> doRegister(true), 800);
                } else {
                    host = null;
                    cb.onError("HID 注册被占用：关一下蓝牙再打开，或点这里重试");
                }
                return;
            }
            // 返回值不可全信：Android 13+ 注册成功与返回值之间存在时序竞态，
            // 会出现「回调已 registered=true、返回值却是 false」的误报，统一等回调确认。
            handler.postDelayed(() -> {
                if (stopping) return;
                if (registered) {
                    registering = false;
                    return;
                }
                registering = false;
                if (!retried) {
                    // 重试只重发 register，绝不能再 unregister —— 会把刚注册好的记录顶掉
                    handler.postDelayed(() -> doRegister(true), 400);
                } else {
                    host = null;
                    cb.onError("HID 注册未生效：关一下蓝牙再打开，或点这里重试");
                }
            }, 1500);
        } catch (SecurityException e) {
            registering = false;
            cb.onError("缺少蓝牙权限，请重新授权");
        } catch (Exception e) {
            registering = false;
            cb.onError("HID 注册异常：" + e.getMessage());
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
        if (l == null) return;
        BluetoothDevice d = host;
        boolean bonded = d != null && d.getBondState() == BluetoothDevice.BOND_BONDED;
        l.onHost(leds, protocol, false, 0, null, bonded);
    }

    private final BluetoothHidDevice.Callback callback = new BluetoothHidDevice.Callback() {

        @Override
        public void onAppStatusChanged(BluetoothDevice pluggedDevice, boolean reg) {
            if (stopping) return;
            registered = reg;
            registering = false;
            if (!reg) {
                host = null;
                cb.onError("HID 服务已注销：关一下蓝牙再打开，或点重试");
                return;
            }
            if (pluggedDevice != null) {
                host = pluggedDevice;
                saveLast(pluggedDevice);
                cb.onConnected(pluggedDevice);
                return;
            }
            cb.onReady();
            // 经典模式下主机不会主动连回来，注册成功后自动回连上次的主机
            String last = prefs.getString(KEY_LAST_HOST, null);
            if (last != null) {
                BluetoothDevice d = findBonded(last);
                if (d != null) connect(d);
            }
        }

        @Override
        public void onConnectionStateChanged(BluetoothDevice device, int st) {
            if (stopping) return;
            if (st == BluetoothProfile.STATE_CONNECTED) {
                host = device;
                saveLast(device);
                cb.onConnected(device);
                pushHost();
            } else if (st == BluetoothProfile.STATE_DISCONNECTED) {
                if (host != null && host.equals(device)) host = null;
                leds = 0;
                cb.onDisconnected();
                pushHost();
            }
        }

        @Override
        public void onGetReport(BluetoothDevice device, byte type, byte id, int bufferSize) {
            // 主机索要当前报告：回一个空状态
            try {
                byte[] data;
                switch (id) {
                    case Descriptors.ID_MOUSE:
                        data = new byte[]{0, 0, 0, 0};
                        break;
                    case Descriptors.ID_CONSUMER:
                        data = new byte[]{0, 0};
                        break;
                    default:
                        data = new byte[Descriptors.LEN_KEYBOARD];
                        break;
                }
                hid.replyReport(device, type, id, data);
            } catch (Exception e) {
                Log.w(TAG, "replyReport", e);
            }
        }

        @Override
        public void onSetReport(BluetoothDevice device, byte type, byte id, byte[] data) {
            // 主机写 LED：bit0 Num、bit1 Caps、bit2 Scroll
            if (data != null && data.length > 0) {
                leds = data[0] & 0x07;
                pushHost();
            }
        }

        @Override
        public void onSetProtocol(BluetoothDevice device, byte p) {
            protocol = p == 0 ? 0 : 1;
            pushHost();
        }

        @Override
        public void onVirtualCableUnplug(BluetoothDevice device) {
            host = null;
            cb.onDisconnected();
        }
    };

    // ------------------------------------------------------------------ 连接

    @SuppressLint("MissingPermission")
    @Override
    public void connect(BluetoothDevice device) {
        if (hid == null || device == null) return;
        try {
            if (!hid.connect(device)) {
                cb.onError("发起连接失败，请确认主机蓝牙可用且已配对");
            }
        } catch (SecurityException e) {
            cb.onError("缺少蓝牙权限");
        } catch (Exception e) {
            cb.onError("连接异常：" + e.getMessage());
        }
    }

    @SuppressLint("MissingPermission")
    @Override
    public void disconnect() {
        if (hid == null || host == null) return;
        try {
            hid.disconnect(host);
        } catch (Exception ignored) {
        }
        host = null;
    }

    // ------------------------------------------------------------------ 发送

    @SuppressLint("MissingPermission")
    @Override
    public boolean send(int reportId, byte[] data) {
        if (hid == null || host == null) return false;
        try {
            return hid.sendReport(host, reportId, data);
        } catch (Exception e) {
            Log.w(TAG, "sendReport", e);
            return false;
        }
    }

    // ------------------------------------------------------------------ 工具

    @SuppressLint("MissingPermission")
    private void saveLast(BluetoothDevice d) {
        try {
            prefs.edit().putString(KEY_LAST_HOST, d.getAddress()).apply();
        } catch (SecurityException ignored) {
        }
    }

    @SuppressLint("MissingPermission")
    private BluetoothDevice findBonded(String addr) {
        if (adapter == null || addr == null) return null;
        try {
            Set<BluetoothDevice> set = adapter.getBondedDevices();
            if (set != null) {
                for (BluetoothDevice d : set) {
                    if (addr.equals(d.getAddress())) return d;
                }
            }
        } catch (SecurityException ignored) {
        }
        return null;
    }

    /** 进程被杀时旧虚拟线缆没拔，会挡住新的注册：先逐个断开已连接的主机 */
    @SuppressLint("MissingPermission")
    private void unplugStale() {
        if (hid == null) return;
        try {
            List<BluetoothDevice> conns = hid.getConnectedDevices();
            if (conns != null) {
                for (BluetoothDevice d : conns) {
                    try {
                        hid.disconnect(d);
                    } catch (Exception ignored) {
                    }
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "unplugStale", e);
        }
    }
}
