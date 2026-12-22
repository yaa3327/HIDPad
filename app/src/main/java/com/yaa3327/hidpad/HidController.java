package com.yaa3327.hidpad;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * 蓝牙输入控制器：把手机注册成一个「鼠标 + 键盘 + 多媒体键」的复合输入设备，
 * 由主机（电脑 / 电视 / 平板 / 手机）直接识别，无需任何驱动程序。
 *
 * 本类只管上报节拍、位移累积与状态分发，具体链路交给 Transport：
 *   - BLE HOGP（默认）：连接间隔可压到 11~15ms，光标顺滑
 *   - 经典蓝牙 HID：兼容不支持 BLE 外设的老主机，上报周期受主机调度约 35~40ms
 */
public class HidController {

    private static final String PREFS = "hidpad";
    private static final String KEY_LAST_HOST = "last_host";
    private static final String KEY_TRANSPORT = "transport";
    /** 取不到系统蓝牙名时的兜底名字 */
    public static final String DEVICE_NAME = "YaaPad";

    /**
     * 主机上看到的设备名。BLE 广播和经典蓝牙 SDP 用的都是系统蓝牙名
     * （BluetoothAdapter.getName()），所以界面里也照这个显示，跟主机那边一致。
     */
    public static String deviceName() {
        try {
            BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
            if (a != null) {
                String n = a.getName();
                if (n != null && !n.trim().isEmpty()) return n.trim();
            }
        } catch (Exception ignored) {
            // 没权限或系统不给，退回兜底名
        }
        return DEVICE_NAME;
    }

    public static final int ST_UNSUPPORTED = 0;
    public static final int ST_NO_PERM = 1;
    public static final int ST_IDLE = 2;
    public static final int ST_REGISTERING = 3;
    public static final int ST_READY = 4;
    public static final int ST_CONNECTED = 5;
    public static final int ST_ERROR = 6;

    /** 传输方式：BLE HOGP */
    public static final int TR_BLE = 0;
    /** 传输方式：经典蓝牙 HID */
    public static final int TR_CLASSIC = 1;

    /** BLE 上报节拍：主机 15ms 取一次包，7ms 一拍刚好压满，再密只会堆包 */
    private static final int TX_MS_BLE = 7;
    /** 经典蓝牙上报节拍：链路受主机调度限制，节拍直接压到最小 */
    private static final int TX_MS_CLASSIC = 6;

    public interface Listener {
        void onStatusChanged();
    }

    private static HidController INSTANCE;

    /** 全局单例：Activity 与前台服务共用同一份注册 */
    public static synchronized HidController get(Context c) {
        if (INSTANCE == null) {
            INSTANCE = new HidController(c.getApplicationContext());
        }
        return INSTANCE;
    }

    private final Context ctx;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final SharedPreferences prefs;
    private final List<Listener> listeners = new ArrayList<>();

    private BluetoothAdapter adapter;
    private Transport transport;
    private volatile Transport.HostListener hostListener;
    private int mode;
    private String lastHostAddr;

    private int state = ST_IDLE;
    private String message = "";

    private int mouseButtons;

    private HandlerThread txThread;
    private Handler txHandler;
    private boolean txActive;
    private int txIdleTicks;
    private final float[] pend = new float[2];
    private final Runnable txTick = () -> txStep();

    public HidController(Context ctx) {
        this.ctx = ctx.getApplicationContext();
        this.prefs = this.ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        this.lastHostAddr = prefs.getString(KEY_LAST_HOST, null);
        this.mode = prefs.getInt(KEY_TRANSPORT, TR_BLE);
    }

    public void addListener(Listener l) {
        if (l != null && !listeners.contains(l)) listeners.add(l);
    }

    public void removeListener(Listener l) {
        listeners.remove(l);
    }

    private void notifyListeners() {
        for (Listener l : new ArrayList<>(listeners)) l.onStatusChanged();
    }

    // ------------------------------------------------------------------ 生命周期

    @SuppressLint("MissingPermission")
    public void start() {
        adapter = BluetoothAdapter.getDefaultAdapter();
        if (adapter == null) {
            setState(ST_UNSUPPORTED, "本机没有蓝牙模块，无法作为输入设备");
            return;
        }
        if (!hasBtPermission()) {
            setState(ST_NO_PERM, "需要「附近的设备」权限才能发送按键");
            return;
        }
        boolean btOn;
        try {
            btOn = adapter.isEnabled() || adapter.getState() == BluetoothAdapter.STATE_ON;
        } catch (SecurityException e) {
            btOn = false;
        }
        if (!btOn) {
            setState(ST_IDLE, "蓝牙未开启，请先打开蓝牙");
            return;
        }
        if (transport == null) {
            transport = createTransport();
            if (transport == null) {
                setState(ST_ERROR, "无法初始化蓝牙传输层");
                return;
            }
            setState(ST_REGISTERING, mode == TR_CLASSIC
                    ? "正在注册经典蓝牙 HID 服务…" : "正在启动蓝牙 HID 服务…");
        } else if (state != ST_READY && state != ST_CONNECTED) {
            // 已就绪/已连接时被重复调 start（前台服务重启、蓝牙状态广播）不要再打回「注册中」
            setState(ST_REGISTERING, mode == TR_CLASSIC
                    ? "正在注册经典蓝牙 HID 服务…" : "正在启动蓝牙 HID 服务…");
        }
        if (!transport.start()) {
            setState(ST_ERROR, mode == TR_CLASSIC
                    ? "经典蓝牙 HID 启动失败，请关闭再打开蓝牙后重试"
                    : "BLE 外设模式启动失败，请关闭再打开蓝牙后重试");
        }
    }

    public void stop() {
        if (transport != null) transport.stop();
    }

    /** 手动重试（点状态栏） */
    @SuppressLint("MissingPermission")
    public void retry() {
        if (transport != null) {
            transport.stop();
            transport = null;
        }
        start();
    }

    private Transport createTransport() {
        Transport t = mode == TR_CLASSIC
                ? new ClassicHid(ctx, transportCallback)
                : new BleHid(ctx, transportCallback);
        t.setHostListener(hostListener);
        return t;
    }

    /** 主机下发状态（键盘灯/协议/链路）的回调，界面用来显示那一行状态 */
    public void setHostListener(Transport.HostListener l) {
        hostListener = l;
        Transport t = transport;
        if (t != null) t.setHostListener(l);
    }

    // ------------------------------------------------------------------ 传输方式切换

    public int getTransportMode() {
        return mode;
    }

    /** 切换传输方式：断开当前链路、按新模式重新注册（立即生效并持久化） */
    @SuppressLint("MissingPermission")
    public void setTransportMode(int m) {
        if (m != TR_CLASSIC) m = TR_BLE;
        if (m == mode && transport != null) return;
        mode = m;
        prefs.edit().putInt(KEY_TRANSPORT, mode).apply();
        resetTx();
        if (transport != null) {
            transport.stop();
            transport = null;
        }
        start();
    }

    private void resetTx() {
        txActive = false;
        txIdleTicks = 0;
        synchronized (pend) {
            pend[0] = 0;
            pend[1] = 0;
        }
    }

    private int txIntervalMs() {
        return mode == TR_CLASSIC ? TX_MS_CLASSIC : TX_MS_BLE;
    }

    private final Transport.Callback transportCallback = new Transport.Callback() {
        @Override
        public void onReady() {
            // 连接比服务注册先到（主机回连）时，别把已连接状态覆盖回「已就绪」
            if (transport != null && transport.isConnected()) return;
            setState(ST_READY, mode == TR_CLASSIC
                    ? "已就绪：在主机蓝牙里配对「" + deviceName() + "」，然后点连接"
                    : "已就绪：在主机蓝牙里搜索并连接「" + deviceName() + "」");
        }

        @Override
        public void onConnected(BluetoothDevice d) {
            try {
                lastHostAddr = d.getAddress();
                prefs.edit().putString(KEY_LAST_HOST, lastHostAddr).apply();
            } catch (SecurityException ignored) {
            }
            setState(ST_CONNECTED, "已连接：" + name(d));
        }

        @Override
        public void onDisconnected() {
            setState(ST_READY, mode == TR_CLASSIC
                    ? "已断开，点连接可重连「" + deviceName() + "」"
                    : "已断开，主机可重新连接「" + deviceName() + "」");
        }

        @Override
        public void onError(String msg) {
            setState(ST_ERROR, msg);
        }
    };

    private boolean hasBtPermission() {
        if (Build.VERSION.SDK_INT >= 31) {
            return ctx.checkSelfPermission("android.permission.BLUETOOTH_CONNECT")
                    == PackageManager.PERMISSION_GRANTED;
        }
        return true;
    }

    // ------------------------------------------------------------------ 连接管理

    @SuppressLint("MissingPermission")
    public List<BluetoothDevice> bondedDevices() {
        List<BluetoothDevice> out = new ArrayList<>();
        if (adapter == null || !hasBtPermission()) return out;
        try {
            Set<BluetoothDevice> set = adapter.getBondedDevices();
            if (set != null) out.addAll(set);
        } catch (SecurityException ignored) {
        }
        return out;
    }

    @SuppressLint("MissingPermission")
    private BluetoothDevice findBonded(String addr) {
        for (BluetoothDevice d : bondedDevices()) {
            try {
                if (addr.equals(d.getAddress())) return d;
            } catch (SecurityException ignored) {
            }
        }
        return null;
    }

    @SuppressLint("MissingPermission")
    public void connectTo(BluetoothDevice device, boolean silent) {
        if (transport == null || device == null) return;
        transport.connect(device);
    }

    /** 优先连上次的主机；没有记录则什么都不做，等主机主动连接 */
    @SuppressLint("MissingPermission")
    public void connectLastOrFirst() {
        BluetoothDevice d = lastHostAddr == null ? null : findBonded(lastHostAddr);
        if (d == null) {
            List<BluetoothDevice> all = bondedDevices();
            if (!all.isEmpty()) d = all.get(0);
        }
        if (d == null) {
            setState(ST_READY, mode == TR_CLASSIC
                    ? "还没有配对过主机，先在主机蓝牙里配对「" + deviceName() + "」"
                    : "在主机蓝牙里搜索「" + deviceName() + "」并连接");
            return;
        }
        connectTo(d, false);
    }

    @SuppressLint("MissingPermission")
    public void disconnect() {
        if (transport == null) return;
        transport.disconnect();
        setState(ST_READY, mode == TR_CLASSIC
                ? "已断开，点连接可重连「" + deviceName() + "」"
                : "已断开，主机可重新连接「" + deviceName() + "」");
    }

    public boolean isConnected() {
        return transport != null && transport.isConnected();
    }

    public String getHostName() {
        BluetoothDevice d = transport == null ? null : transport.getDevice();
        return d == null ? "" : name(d);
    }

    @SuppressLint("MissingPermission")
    private String name(BluetoothDevice d) {
        try {
            String n = d.getName();
            return n == null || n.isEmpty() ? d.getAddress() : n;
        } catch (SecurityException e) {
            return "主机";
        }
    }

    public int getState() {
        return state;
    }

    public String getMessage() {
        return message;
    }

    private void setState(int st, String msg) {
        state = st;
        message = msg;
        notifyListeners();
    }

    // ------------------------------------------------------------------ 发送报告

    private boolean send(int reportId, byte[] data) {
        return transport != null && transport.send(reportId, data);
    }

    private boolean sendMouse(int dx, int dy, int wheel) {
        return send(Descriptors.ID_MOUSE, new byte[]{
                (byte) mouseButtons,
                (byte) clamp(dx, -127, 127),
                (byte) clamp(dy, -127, 127),
                (byte) clamp(wheel, -127, 127)});
    }

    /** 相对移动光标：先进累积器，由固定节拍统一发出 */
    public void mouseMove(float dx, float dy) {
        if (transport == null || !transport.isConnected()) return;
        synchronized (pend) {
            pend[0] += dx;
            pend[1] += dy;
        }
        ensureTx();
    }

    /**
     * 重置光标位置（开空中鼠标时用）：先往左上角撞一下——不管什么分辨率都会夹在边上，
     * 再按屏幕尺寸走半个屏，光标就落在正中间。相当于给光标做了次「归位」。
     */
    public void recenter(int sw, int sh) {
        if (transport == null || !transport.isConnected()) return;
        synchronized (pend) {
            pend[0] = 0f;
            pend[1] = 0f;
        }
        mouseMove(-3000f, -3000f);
        final int hw = Math.max(sw, 200) / 2;
        final int hh = Math.max(sh, 200) / 2;
        new Handler(Looper.getMainLooper()).postDelayed(() -> mouseMove(hw, hh), 320);
    }

    /** 位移源：倾斜模式把待发位移放在这里，由发送节拍自己来取，避免两个定时器互相打架 */    public interface MoveSource {
        void pull(float[] out, float maxStep);
    }

    private volatile MoveSource moveSource;
    private final float[] srcBuf = new float[2];

    public void setMoveSource(MoveSource s) {
        moveSource = s;
    }

    /** 只唤醒发送循环，不增加位移 */
    public void touchTx() {
        if (transport == null || !transport.isConnected()) return;
        ensureTx();
    }

    private void ensureTx() {
        if (txActive) return;
        txActive = true;
        txIdleTicks = 0;
        if (txHandler == null) {
            txThread = new HandlerThread("hid-tx");
            txThread.start();
            txHandler = new Handler(txThread.getLooper());
        }
        txHandler.postDelayed(txTick, txIntervalMs());
    }

    private void txStep() {
        if (!txActive) return;
        if (transport == null || !transport.isConnected()) {
            txActive = false;
            return;
        }
        // 先向位移源要这一拍的量，保证生产和发送在同一个节拍上，不会出现相位错开导致的顿挫
        MoveSource ms = moveSource;
        if (ms != null) {
            ms.pull(srcBuf, 25f);
            if (srcBuf[0] != 0f || srcBuf[1] != 0f) {
                synchronized (pend) {
                    pend[0] += srcBuf[0];
                    pend[1] += srcBuf[1];
                }
            }
        }
        int ix, iy;
        synchronized (pend) {
            ix = (int) pend[0];
            iy = (int) pend[1];
            if (ix == 0 && pend[0] >= 1f) ix = 1;
            if (ix == 0 && pend[0] <= -1f) ix = -1;
            if (iy == 0 && pend[1] >= 1f) iy = 1;
            if (iy == 0 && pend[1] <= -1f) iy = -1;
            int cx = clamp(ix, -127, 127);
            int cy = clamp(iy, -127, 127);
            if (cx != 0) pend[0] -= cx;
            if (cy != 0) pend[1] -= cy;
            ix = cx;
            iy = cy;
        }
        if (ix != 0 || iy != 0) {
            if (sendMouse(ix, iy, 0)) {
                txIdleTicks = 0;
            } else {
                // 链路忙：位移退回去，下一拍再发，保证不丢
                synchronized (pend) {
                    pend[0] += ix;
                    pend[1] += iy;
                }
                txIdleTicks++;
            }
        } else {
            txIdleTicks++;
        }
        if (txIdleTicks > 25) {
            txActive = false;
            return;
        }
        txHandler.postDelayed(txTick, txIntervalMs());
    }

    public void mouseButton(int mask, boolean down) {
        if (down) {
            mouseButtons |= mask;
        } else {
            mouseButtons &= ~mask;
        }
        sendMouse(0, 0, 0);
    }

    public void mouseClick(int mask) {
        mouseButton(mask, true);
        handler.postDelayed(() -> mouseButton(mask, false), 40);
    }

    public void mouseDoubleClick(int mask) {
        mouseClick(mask);
        handler.postDelayed(() -> mouseClick(mask), 120);
    }

    public void wheel(int notches) {
        if (notches == 0) return;
        sendMouse(0, 0, notches);
    }

    public void key(int usage, int mods) {
        byte[] d = new byte[Descriptors.LEN_KEYBOARD];
        d[0] = (byte) mods;
        d[2] = (byte) usage;
        send(Descriptors.ID_KEYBOARD, d);
        handler.postDelayed(() -> send(Descriptors.ID_KEYBOARD, new byte[Descriptors.LEN_KEYBOARD]), 22);
    }

    /** 逐字符发送（英文/数字/符号），间隔 45ms 避免主机丢键 */
    public void text(String s) {
        if (s == null) return;
        int delay = 0;
        for (int i = 0; i < s.length(); i++) {
            int[] k = KeyMap.fromChar(s.charAt(i));
            if (k == null) continue;
            final int usage = k[0], mods = k[1];
            handler.postDelayed(() -> key(usage, mods), delay);
            delay += 45;
        }
    }

    public void consumer(int code) {
        byte[] d = new byte[Descriptors.LEN_CONSUMER];
        d[0] = (byte) (code & 0xFF);
        d[1] = (byte) ((code >> 8) & 0xFF);
        send(Descriptors.ID_CONSUMER, d);
        handler.postDelayed(() -> send(Descriptors.ID_CONSUMER, new byte[Descriptors.LEN_CONSUMER]), 30);
    }

    /** 手柄整包发送：按钮 2 字节 + 十字键 1 字节 + 4 个轴（左X 左Y 右X 右Y，0-255） */
    public void gamepad(byte[] payload) {
        if (payload == null || payload.length != Descriptors.LEN_GAMEPAD) return;
        send(Descriptors.ID_GAMEPAD, payload);
    }

    private static int clamp(int v, int min, int max) {
        return v < min ? min : (v > max ? max : v);
    }
}
