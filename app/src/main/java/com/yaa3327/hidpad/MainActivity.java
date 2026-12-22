package com.yaa3327.hidpad;

import android.Manifest;
import android.app.Activity;
import android.app.Dialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Build;
import android.os.BatteryManager;
import android.os.Bundle;
import android.text.Editable;
import android.text.Spannable;
import android.text.SpannableStringBuilder;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/**
 * 万能输入：把手机变成蓝牙鼠标 / 键盘 / 遥控器（标准 HID 设备，主机无需装任何软件）。
 */
public class MainActivity extends Activity implements HidController.Listener, SensorEventListener {

    private static final int REQ_ENABLE = 11;
    private static final int REQ_DISCOVER = 12;
    private static final int REQ_PERM = 13;

    private static final String[] TAB_NAMES = {"鼠标", "键盘", "遥控", "手柄"};

    private HiddenPrefs prefs;

    private HidController hid;

    private TextView tvStatus, tvHint, btnConnect, btnDiscover;
    private GradientDrawable dotBg;
    private final TextView[] tabViews = new TextView[4];
    private final View[] panels = new View[4];
    private LinearLayout rootBox;
    /** 摇杆把轴值和轻点交回宿主上报 */
    private final StickView.Sink padSink = new StickView.Sink() {
        @Override
        public void sync() {
            padSync();
        }

        @Override
        public void click(int bit, boolean down) {
            if (down) padButtons |= bit;
            else padButtons &= ~bit;
            padSync();
        }
    };

    private View headerBar, tabBar;
    private View padLandscape;
    private TextView padFsLand, padBatt, padModeBtn, padAbBtn;
    private final TriggerView[] trigViews = new TriggerView[Descriptors.LEN_GAMEPAD];
    private boolean battOn;
    private boolean padFullscreen;
    private int tabIndex = 0;

    private TouchpadView pad;
    private SoftKeyboardView kb;
    private EditText edit;
    private int lastLen = 0;
    private boolean syncing = false;

    private float sens = 1.0f;
    private int themeMode = 0;

    private SensorManager sm;
    private final android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
    /** 传感器与节拍驱动放在独立线程：主线程还要画界面，7ms 定时器在主线程会被拖成几十毫秒 */
    private android.os.HandlerThread sensThread;
    private android.os.Handler sensHandler;

    private boolean sensThreadReady() {
        if (sensHandler != null) return true;
        sensThread = new android.os.HandlerThread("hid-sens", android.os.Process.THREAD_PRIORITY_URGENT_DISPLAY);
        sensThread.start();
        sensHandler = new android.os.Handler(sensThread.getLooper());
        return true;
    }
    private volatile boolean airMouse = false;
    private long lastGyroNs = 0;
    private long lastTiltNs = 0;
    private float fgx = 0f, fgy = 0f;
    /** 倾斜（摆动）模式：以开启瞬间姿态为中立位 */
    private volatile boolean airTilt = false;
    /** 左右反转 */
    private volatile boolean airInvert = false;
    private float fax = 0f, fay = 0f;
    private float calX = 0f, calY = 0f;
    // 倾斜模式当前相对水平基准的角度（度），由传感器线程写、发送线程读
    private volatile float angX = 0f, angY = 0f;
    private long lastPullNs = 0L;
    private int calN = 0;
    private float calSx = 0f, calSy = 0f;
    /** 倾斜(定位)模式：待发位移缓冲与回程锚点 */
    private float mvX = 0f, mvY = 0f;
    private final Object mvLock = new Object();
    private float ancX = 0f, ancY = 0f;
    /** 倾斜模式用游戏旋转矢量时的中间量 */
    private boolean tiltUseRv = false;
    private final float[] rm = new float[9];
    private final float[] tmpV = new float[3];
    /** 中立姿态四元数与相对旋转中间量 */
    private final float[] q0 = new float[4];
    private final float[] tmpQ = new float[4];
    private final float[] ang = new float[3];
    private boolean q0Ok = false;
    private int dbgN = 0;
    private TextView airBtn;
    private TextView hostRow;
    private LinearLayout airKeyRow;

    /** 极简的偏好存储包装（避免和系统 SharedPreferences 混淆） */
    private static class HiddenPrefs {
        final SharedPreferences sp;

        HiddenPrefs(Context c) {
            sp = c.getSharedPreferences("hidpad", Context.MODE_PRIVATE);
        }
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        prefs = new HiddenPrefs(this);
        sens = prefs.sp.getFloat("sens", 1.0f);
        themeMode = prefs.sp.getInt("theme", 0);
        airInvert = prefs.sp.getBoolean("air_invert", false);
        airTilt = prefs.sp.getBoolean("air_tilt", false);
        PadMode.load(this);
        AbSwap.load(this);
        if (getIntent().hasExtra("theme")) {
            themeMode = getIntent().getIntExtra("theme", themeMode);
            prefs.sp.edit().putInt("theme", themeMode).apply();
        }
        Ui.apply(isDarkTheme());
        sm = (SensorManager) getSystemService(Context.SENSOR_SERVICE);

        hid = HidController.get(this);
        hid.addListener(this);

        setContentView(buildUi());
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        applySystemBars();
        if (Build.VERSION.SDK_INT >= 28) {
            WindowManager.LayoutParams wlp = getWindow().getAttributes();
            wlp.layoutInDisplayCutoutMode = Build.VERSION.SDK_INT >= 30
                    ? WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                    : WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(wlp);
        }
        getWindow().setBackgroundDrawable(new ColorDrawable(Ui.BG));
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
        } else {
            getWindow().getDecorView().setSystemUiVisibility(applySystemBarsFlags());
        }
        if (rootBox != null) rootBox.requestApplyInsets();
        hid.setHostListener((leds, proto, susp, mtu, phy, bonded) ->
                runOnUiThread(() -> updateHostRow(leds, proto, susp, mtu, phy, bonded)));
        refreshStatus();
        requestPermsIfNeeded();
        startHidService();
    }

    /** 状态栏/导航栏跟随应用主题：底色跟着变，图标黑白也跟着反转 */
    private int applySystemBarsFlags() {
        View dv = getWindow().getDecorView();
        return dv.getSystemUiVisibility() | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
    }

    private void applySystemBars() {
        boolean dark = isDarkTheme();
        Window w = getWindow();
        w.setStatusBarColor(Ui.BAR);
        w.setNavigationBarColor(Ui.BAR);
        View dv = w.getDecorView();
        int flags = dv.getSystemUiVisibility();
        if (dark) {
            flags &= ~(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        } else {
            flags |= (View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        }
        dv.setSystemUiVisibility(flags);
    }

    /** 主题：0 跟随系统，1 浅色，2 深色 */
    private boolean isDarkTheme() {
        if (themeMode == 1) return false;
        if (themeMode == 2) return true;
        return (getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
    }

    private void setThemeMode(int mode) {
        themeMode = mode;
        prefs.sp.edit().putInt("theme", mode).apply();
        Ui.apply(isDarkTheme());
        recreate();
    }

    private void startHidService() {
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                startForegroundService(new Intent(this, HidService.class));
            } else {
                startService(new Intent(this, HidService.class));
            }
        } catch (Exception e) {
            hid.start();
        }
    }

    /** 顶部电量：手机自身电池（手柄电池是模拟的，主机看不到） */
    private final BroadcastReceiver battRx = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            if (i == null) return;
            int lvl = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int sc = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            int st = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
            if (lvl < 0 || sc <= 0) return;
            int pct = Math.round(lvl * 100f / sc);
            boolean chg = st == BatteryManager.BATTERY_STATUS_CHARGING
                    || st == BatteryManager.BATTERY_STATUS_FULL;
            if (padBatt != null) padBatt.setText((chg ? "⚡" : "🔋") + pct + "%");
        }
    };

    @Override
    protected void onResume() {
        super.onResume();
        hid.start();
        if (!battOn) {
            registerReceiver(battRx, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            battOn = true;
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        stopAirMouse();
        padReset();
        if (battOn) {
            try {
                unregisterReceiver(battRx);
            } catch (Exception ignored) {
            }
            battOn = false;
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        stopAirMouse();
        if (sensThread != null) {
            sensThread.quitSafely();
            sensThread = null;
            sensHandler = null;
        }
        // 注册交给前台服务持有，退出界面不断开
        hid.removeListener(this);
    }

    // ================================================================ UI 搭建

    private View buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);
        int h = Ui.dp(this, 12);
        root.setPadding(h, Ui.dp(this, 8), h, Ui.dp(this, 8));

        rootBox = root;
        root.setOnApplyWindowInsetsListener((v, ins) -> {
            if (padFullscreen) {
                int cutL = 0, cutR = 0;
                if (Build.VERSION.SDK_INT >= 30) {
                    android.graphics.Insets ci = ins.getInsets(
                            android.view.WindowInsets.Type.displayCutout());
                    cutL = ci.left;
                    cutR = ci.right;
                }
                // 左右取同一个值，避开挖孔的同时保持左右对称
                int side = Math.max(Ui.dp(this, 8), Math.max(cutL, cutR));
                v.setPadding(side, Ui.dp(this, 10), side, Ui.dp(this, 14));
                return ins;
            }
            int top, bottom;
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets i = ins.getInsets(android.view.WindowInsets.Type.systemBars()
                        | android.view.WindowInsets.Type.displayCutout());
                top = i.top;
                bottom = i.bottom;
            } else {
                top = ins.getSystemWindowInsetTop();
                bottom = ins.getSystemWindowInsetBottom();
            }
            if (top <= 0) top = statusBarPx();
            if (bottom <= 0) bottom = navBarPx();
            v.setPadding(Ui.dp(this, 12), top + Ui.dp(this, 8),
                    Ui.dp(this, 12), bottom + Ui.dp(this, 8));
            return ins;
        });
        headerBar = buildHeader();
        root.addView(headerBar);

        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = Ui.dp(this, 10);
        tabBar = buildTabs();
        root.addView(tabBar, tlp);

        FrameLayout content = new FrameLayout(this);
        panels[0] = buildMousePanel();
        panels[1] = buildKeyPanel();
        panels[2] = buildRemotePanel();
        panels[3] = buildPadPanel();
        for (View p : panels) {
            content.addView(p, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        clp.topMargin = Ui.dp(this, 8);
        root.addView(content, clp);

        selectTab(Math.max(0, Math.min(3, getIntent().getIntExtra("tab", tabIndex))));
        return root;
    }

    private View buildHeader() {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);

        row.setGravity(Gravity.CENTER_VERTICAL);

        View dot = new View(this);
        dotBg = new GradientDrawable();
        dotBg.setShape(GradientDrawable.OVAL);
        dotBg.setColor(Ui.SUB);
        dot.setBackground(dotBg);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(Ui.dp(this, 9), Ui.dp(this, 9));
        dlp.rightMargin = Ui.dp(this, 8);
        row.addView(dot, dlp);

        tvStatus = Ui.text(this, "未启用", 15, Ui.TEXT, true);
        tvStatus.setSingleLine(true);
        tvStatus.setEllipsize(TextUtils.TruncateAt.END);
        tvStatus.setOnClickListener(v -> {
            if (hid != null && hid.getState() == HidController.ST_ERROR) showErrorActions();
        });
        row.addView(tvStatus, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        btnDiscover = Ui.pill(this, "被发现", Ui.CARD, Ui.SUB, 12);
        btnDiscover.setOnClickListener(v -> requestDiscoverable());
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(this, 38));
        blp.leftMargin = Ui.dp(this, 6);
        row.addView(btnDiscover, blp);

        btnConnect = Ui.pill(this, "连接", Ui.ACCENT, 0xFFFFFFFF, 12);
        btnConnect.setOnClickListener(v -> onConnectClick());
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(this, 38));
        clp.leftMargin = Ui.dp(this, 6);
        row.addView(btnConnect, clp);

        col.addView(row);

        tvHint = Ui.text(this, "", 11.5f, Ui.SUB, false);
        tvHint.setSingleLine(true);
        tvHint.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.topMargin = Ui.dp(this, 5);
        hlp.leftMargin = Ui.dp(this, 1);
        col.addView(tvHint, hlp);

        // 主机状态：就贴在「已连接」下面，正常连接时正好顶上原来空着的提示行位置
        hostRow = Ui.text(this, "", 11.5f, Ui.SUB, false);
        hostRow.setSingleLine(true);
        hostRow.setEllipsize(TextUtils.TruncateAt.END);
        hostRow.setVisibility(View.GONE);
        LinearLayout.LayoutParams hrlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hrlp.topMargin = Ui.dp(this, 3);
        hrlp.leftMargin = Ui.dp(this, 1);
        col.addView(hostRow, hrlp);
        return col;
    }

    private View buildTabs() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackground(Ui.round(Ui.BAR, 12, this));
        bar.setPadding(Ui.dp(this, 3), Ui.dp(this, 3), Ui.dp(this, 3), Ui.dp(this, 3));

        for (int i = 0; i < TAB_NAMES.length; i++) {
            final int idx = i;
            TextView t = Ui.pill(this, TAB_NAMES[i], 0x00000000, Ui.SUB, 13);
            t.setOnClickListener(v -> selectTab(idx));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, Ui.dp(this, 36), 1f);
            lp.rightMargin = Ui.dp(this, 3);
            bar.addView(t, lp);
            tabViews[i] = t;
        }

        TextView gear = Ui.pill(this, "⚙", 0x00000000, Ui.SUB, 15);
        gear.setOnClickListener(v -> showSettings());
        bar.addView(gear, new LinearLayout.LayoutParams(Ui.dp(this, 40), Ui.dp(this, 36)));
        return bar;
    }

    private void selectTab(int idx) {
        tabIndex = idx;
        for (int i = 0; i < TAB_NAMES.length; i++) {
            boolean on = i == idx;
            tabViews[i].setTextColor(on ? Ui.ACCENT : Ui.SUB);
            tabViews[i].setTypeface(null, on ? android.graphics.Typeface.BOLD
                    : android.graphics.Typeface.NORMAL);
            tabViews[i].setBackground(on ? Ui.round(Ui.TABSEL, 10, this)
                    : Ui.ripple(this, 0x00000000, 10));
            panels[i].setVisibility(on ? View.VISIBLE : View.GONE);
        }
        if (idx != 2) stopAirMouse();
        if (idx == 3 && !padFullscreen) togglePadFs(true);
        else if (idx != 3) padReset();
    }

    // ---------------------------------------------------------------- 鼠标页

    private View buildMousePanel() {
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);

        pad = new TouchpadView(this);
        pad.setSensitivity(sens);
        pad.setListener(new TouchpadView.Listener() {
            @Override
            public void onMove(float dx, float dy) {
                hid.mouseMove(dx, dy);
            }

            @Override
            public void onLeftClick() {
                hid.mouseClick(1);
            }

            @Override
            public void onDoubleClick() {
                hid.mouseDoubleClick(1);
            }

            @Override
            public void onRightClick() {
                hid.mouseClick(2);
            }

            @Override
            public void onScroll(int notches) {
                hid.wheel(notches);
            }
        });
        v.addView(pad, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 62));
        blp.topMargin = Ui.dp(this, 8);

        addWideButton(bar, "左键", 1.25f, () -> hid.mouseClick(1));
        addWideButton(bar, "右键", 1.25f, () -> hid.mouseClick(2));
        addWideButton(bar, "中键", 1f, () -> hid.mouseClick(4));
        addWideButton(bar, "滚轮 ↑", 1.1f, () -> hid.wheel(1));
        addWideButton(bar, "滚轮 ↓", 1.1f, () -> hid.wheel(-1));

        v.addView(bar, blp);
        return v;
    }

    private void addWideButton(LinearLayout row, String label, float weight, Runnable r) {
        TextView t = Ui.pill(this, label, Ui.CARD, Ui.TEXT, 14.5f);
        t.setOnClickListener(v -> r.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, weight);
        lp.rightMargin = Ui.dp(this, 6);
        row.addView(t, lp);
    }

    // ---------------------------------------------------------------- 键盘页

    private View buildKeyPanel() {
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);

        edit = new EditText(this);
        edit.setSingleLine(true);
        edit.setTextSize(14);
        edit.setTextColor(Ui.TEXT);
        edit.setHintTextColor(Ui.SUB);
        edit.setHint("");
        edit.setBackground(Ui.round(Ui.CARD, 12, this));
        edit.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 12), 0);
        edit.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);

        addFuncPad(v);

        kb = new SoftKeyboardView(this);
        kb.setSink((usage, mods) -> hid.key(usage, mods));
        LinearLayout.LayoutParams klp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        klp.topMargin = Ui.dp(this, 4);
        v.addView(kb, klp);

        edit.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int st, int c, int a) {
            }

            @Override
            public void onTextChanged(CharSequence s, int st, int b, int c) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (syncing) return;
                String now = s.toString();
                if (now.length() > lastLen) {
                    String added = now.substring(lastLen);
                    for (char c : added.toCharArray()) {
                        int[] k = KeyMap.fromChar(c);
                        if (k != null) hid.key(k[0], k[1]);
                    }
                } else if (now.length() < lastLen) {
                    for (int i = 0; i < lastLen - now.length(); i++) {
                        hid.key(KeyMap.K_BACKSPACE, 0);
                    }
                }
                lastLen = now.length();
                if (now.length() > 30) {
                    syncing = true;
                    edit.setText("");
                    syncing = false;
                    lastLen = 0;
                }
            }
        });
        return v;
    }

    private void addChip(LinearLayout row, String label, int usage, int mods) {
        TextView t = Ui.pill(this, label, Ui.CARD, Ui.TEXT, 12);
        t.setOnClickListener(v -> hid.key(usage, mods));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(this, 36));
        lp.rightMargin = Ui.dp(this, 6);
        row.addView(t, lp);
    }

    // ------------------------------------------------- 功能键面板（分组 + 可滑动）

    private static final String[] FUNC_NAMES = {"常用", "F 键", "编辑", "组合", "符号"};

    private LinearLayout funcChips;
    private LinearLayout funcGrid;
    private int funcGroup = 0;

    private void addFuncPad(LinearLayout parent) {
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        funcChips = new LinearLayout(this);
        funcChips.setOrientation(LinearLayout.HORIZONTAL);
        funcChips.setPadding(0, Ui.dp(this, 6), Ui.dp(this, 4), Ui.dp(this, 2));
        for (int i = 0; i < FUNC_NAMES.length; i++) {
            final int idx = i;
            TextView t = Ui.pill(this, FUNC_NAMES[i], 0, Ui.SUB, 11.5f);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = Ui.dp(this, 6);
            t.setOnClickListener(v -> {
                funcGroup = idx;
                paintFuncChips();
                fillFuncGrid();
            });
            funcChips.addView(t, lp);
        }
        hs.addView(funcChips);
        parent.addView(hs, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sv.setBackground(Ui.round(Ui.CARD, 14, this));
        sv.setPadding(Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8));
        sv.setClipToPadding(false);
        funcGrid = new LinearLayout(this);
        funcGrid.setOrientation(LinearLayout.VERTICAL);
        sv.addView(funcGrid, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        slp.topMargin = Ui.dp(this, 4);
        parent.addView(sv, slp);

        paintFuncChips();
        fillFuncGrid();
    }

    private void paintFuncChips() {
        for (int i = 0; i < funcChips.getChildCount(); i++) {
            TextView t = (TextView) funcChips.getChildAt(i);
            boolean on = i == funcGroup;
            t.setTextColor(on ? 0xFFFFFFFF : Ui.SUB);
            t.setBackground(on ? Ui.ripple(this, Ui.ACCENT, 11)
                    : Ui.ripple(this, Ui.CARD, 11));
        }
    }

    /** 往网格里塞一组键：label / usage / mods */
    private void fillFuncGrid() {
        funcGrid.removeAllViews();
        List<String> labels = new ArrayList<>();
        List<int[]> codes = new ArrayList<>();

        switch (funcGroup) {
            case 1:
                for (int i = 1; i <= 12; i++) {
                    labels.add("F" + i);
                    codes.add(new int[]{KeyMap.fkey(i), 0});
                }
                break;
            case 2:
                keys(labels, codes, "Ins", KeyMap.K_INSERT, 0, "Del", KeyMap.K_DELETE, 0,
                        "Home", KeyMap.K_HOME, 0, "End", KeyMap.K_END, 0,
                        "PgUp", KeyMap.K_PGUP, 0, "PgDn", KeyMap.K_PGDN, 0,
                        "PrtSc", KeyMap.K_PRTSCN, 0, "Menu", KeyMap.K_MENUKEY, 0,
                        "←", KeyMap.K_LEFT, 0, "↑", KeyMap.K_UP, 0,
                        "↓", KeyMap.K_DOWN, 0, "→", KeyMap.K_RIGHT, 0);
                break;
            case 3:
                keys(labels, codes,
                        "Ctrl+C", 0x06, KeyMap.MOD_CTRL, "Ctrl+V", 0x19, KeyMap.MOD_CTRL,
                        "Ctrl+X", 0x1B, KeyMap.MOD_CTRL, "Ctrl+Z", 0x1D, KeyMap.MOD_CTRL,
                        "Ctrl+A", 0x04, KeyMap.MOD_CTRL, "Ctrl+S", 0x16, KeyMap.MOD_CTRL,
                        "Ctrl+F", 0x09, KeyMap.MOD_CTRL, "Ctrl+P", 0x13, KeyMap.MOD_CTRL,
                        "Ctrl+W", 0x1A, KeyMap.MOD_CTRL, "Ctrl+T", 0x17, KeyMap.MOD_CTRL,
                        "Alt+Tab", KeyMap.K_TAB, KeyMap.MOD_ALT,
                        "Alt+F4", KeyMap.K_F4, KeyMap.MOD_ALT,
                        "Ctrl+Shift+Esc", KeyMap.K_ESC, KeyMap.MOD_CTRL | KeyMap.MOD_SHIFT,
                        "Win+D", 0x07, KeyMap.MOD_GUI,
                        "Win+E", 0x08, KeyMap.MOD_GUI,
                        "Win+R", 0x15, KeyMap.MOD_GUI,
                        "Win+L", 0x0F, KeyMap.MOD_GUI,
                        "Win", 0, KeyMap.MOD_GUI);
                break;
            case 4:
                for (char c : "`-=[]\\;',./!@#$%^&*()_+{}|:\"<>?".toCharArray()) {
                    int[] k = KeyMap.fromChar(c);
                    if (k == null) continue;
                    labels.add(String.valueOf(c));
                    codes.add(k);
                }
                break;
            default:
                keys(labels, codes, "Esc", KeyMap.K_ESC, 0, "Tab", KeyMap.K_TAB, 0,
                        "⌫", KeyMap.K_BACKSPACE, 0, "⏎", KeyMap.K_ENTER, 0,
                        "空格", KeyMap.K_SPACE, 0, "Caps", KeyMap.K_CAPSLOCK, 0,
                        "Shift", 0, KeyMap.MOD_SHIFT, "Ctrl", 0, KeyMap.MOD_CTRL,
                        "Alt", 0, KeyMap.MOD_ALT, "Win", 0, KeyMap.MOD_GUI);
        }

        int perRow = 5;
        LinearLayout row = null;
        for (int i = 0; i < labels.size(); i++) {
            if (i % perRow == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 38));
                rlp.bottomMargin = Ui.dp(this, 5);
                funcGrid.addView(row, rlp);
            }
            String lb = labels.get(i);
            float ts = lb.length() >= 10 ? 10f : lb.length() >= 7 ? 11f : 12.5f;
            TextView t = Ui.pill(this, lb, Ui.CARD2, Ui.TEXT, ts);
            final int u = codes.get(i)[0];
            final int m = codes.get(i)[1];
            if (m == -1) {
                t.setOnClickListener(v -> selectTab(2));
            } else {
                t.setOnClickListener(v -> hid.key(u, m));
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
            if (i % perRow != perRow - 1) lp.rightMargin = Ui.dp(this, 5);
            row.addView(t, lp);
        }
        // 最后一行补齐，保证左对齐不被拉伸
        if (row != null) {
            int filled = labels.size() % perRow;
            if (filled != 0) {
                for (int i = filled; i < perRow; i++) {
                    View ph = new View(this);
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                            0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
                    if (i != perRow - 1) lp.rightMargin = Ui.dp(this, 5);
                    row.addView(ph, lp);
                }
            }
        }
    }

    private static void keys(List<String> labels, List<int[]> codes, Object... items) {
        for (int i = 0; i + 2 < items.length; i += 3) {
            labels.add((String) items[i]);
            codes.add(new int[]{(Integer) items[i + 1], (Integer) items[i + 2]});
        }
    }

    // ---------------------------------------------------------------- 手柄页

    // 位序必须与描述符里的按钮 Usage 号一一对应（安卓按 Usage 号映射键值）
    // 顺序照安卓 BTN_A(304) 起的键码排：1=A 2=B 3=C 4=X 5=Y 6=Z 7=L1 8=R1 9=L2 10=R2
    // 11=SELECT 12=START 13=MODE 14=THUMBL 15=THUMBR
    private static final int BTN_A = 1 << 0, BTN_B = 1 << 1, BTN_X = 1 << 3, BTN_Y = 1 << 4,
            BTN_LB = 1 << 6, BTN_RB = 1 << 7, BTN_LT = 1 << 8, BTN_RT = 1 << 9,
            BTN_BACK = 1 << 10, BTN_START = 1 << 11, BTN_GUIDE = 1 << 12,
            BTN_L3 = 1 << 13, BTN_R3 = 1 << 14;

    private final byte[] padState = new byte[Descriptors.LEN_GAMEPAD];

    /** 16 位小端写入 */
    private static void putShort(byte[] b, int off, int v) {
        b[off] = (byte) (v & 0xFF);
        b[off + 1] = (byte) ((v >> 8) & 0xFF);
    }

    private static int getShort(byte[] b, int off) {
        return (b[off] & 0xFF) | ((b[off + 1] & 0xFF) << 8);
    }

    /** X 与 Y 两位对调（PC 模式用来抵消 Linux/SDL 的方向映射） */
    private static int swapXY(int b) {
        int x = (b >> 3) & 1;
        int y = (b >> 4) & 1;
        if (x == y) return b;
        return b ^ (1 << 3) ^ (1 << 4);
    }

    /** A 与 B 两位对调（Xbox 与 Switch 的 A/B 物理位置相反） */
    private static int swapAB(int b) {
        int a = b & 1;
        int bb = (b >> 1) & 1;
        if (a == bb) return b;
        return b ^ 1 ^ (1 << 1);
    }
    private int padButtons;
    private int lastLoggedBtn = -1;
    private int padHat = 15;
    private boolean padPending;
    private boolean hatUp, hatDown, hatLeft, hatRight;

    private final Runnable padTick = () -> {
        padPending = false;
        if (padButtons != lastLoggedBtn) {
            lastLoggedBtn = padButtons;
            android.util.Log.d("HIDPAD", "btn=0x" + Integer.toHexString(padButtons));
        }
        if (hid == null) return;
        byte[] d;
        synchronized (padState) {
            d = padState.clone();
            // 扳机只推到底（约 9 成）时才补 L2/R2 键位，中间开度靠模拟轴传
            int b = padButtons;
            if ((padState[7] & 0xFF) > 230) b |= BTN_LT;
            if ((padState[8] & 0xFF) > 230) b |= BTN_RT;
            // PC 模式：Linux 的 BTN_X 就是 BTN_NORTH、BTN_Y 就是 BTN_WEST，
            // SDL 按方向映射会把两者换回来，这里先把 X/Y 位对调抵消掉
            if (PadMode.isPc()) b = swapXY(b);
            if (AbSwap.isOn()) b = swapAB(b);
            d[0] = (byte) (b & 0xFF);
            d[1] = (byte) ((b >> 8) & 0xFF);
            d[2] = (byte) padHat;
            // padState[7]/[8] 就是逻辑开度，直接落 Z/Rz 两个字节
        }
        hid.gamepad(d);
    };

    /** 状态变化后 8ms 合并发送，避免触摸事件把链路刷爆 */
    private void padSync() {
        if (!padPending) {
            padPending = true;
            handler.postDelayed(padTick, 8);
        }
    }

    /** 复位：摇杆回中、按钮全松、十字键松开 */
    private void padReset() {
        synchronized (padState) {
            java.util.Arrays.fill(padState, (byte) 0);   // 按钮、扳机先清零
            // 摇杆是 0..255 无符号，中位 128；不写成 128 主机会把摇杆当成一直压在最小端
            padState[3] = (byte) 128;
            padState[4] = (byte) 128;
            padState[5] = (byte) 128;
            padState[6] = (byte) 128;
        }
        if (trigViews[0] != null) trigViews[0].setVal(0);
        if (trigViews[1] != null) trigViews[1].setVal(0);
        padButtons = 0;
        hatUp = hatDown = hatLeft = hatRight = false;
        padHat = 15;
        padSync();
    }

    private void padHatSync() {
        int ax = (hatRight ? 1 : 0) - (hatLeft ? 1 : 0);
        int ay = (hatDown ? 1 : 0) - (hatUp ? 1 : 0);
        if (ax == 0 && ay == 0) padHat = 15;
        else if (ax == 0) padHat = ay > 0 ? 4 : 0;
        else if (ay == 0) padHat = ax > 0 ? 2 : 6;
        else if (ax > 0) padHat = ay > 0 ? 3 : 1;
        else padHat = ay > 0 ? 5 : 7;
        padSync();
    }

    private View buildPadPanel() {
        padReset();
        FrameLayout box = new FrameLayout(this);
        padLandscape = buildPadLandscape();
        box.addView(padLandscape, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return box;
    }


    /** 横屏 X360 风格：LT/LB 左上、RB/RT 右上，电量与全屏在顶部中间；
     *  左摇杆左上、十字键左下、ABXY 右上、右摇杆右下，中间触控板，底部返回/开始 */
    private View buildPadLandscape() {
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);

        int shortDp = shortSideDp();
        int stick = clampInt(Math.round(shortDp * 0.35f), 110, 180);
        int cluster = clampInt(Math.round(shortDp * 0.35f), 120, 190);
        int faceBtn = clampInt(Math.round(cluster * 0.31f), 40, 60);
        int dirBtn = clampInt(Math.round(cluster * 0.29f), 38, 54);

        // ---------------- 顶行：LT LB [电量][⛶] RB RT
        FrameLayout top = new FrameLayout(this);

        LinearLayout leftTop = new LinearLayout(this);
        leftTop.setOrientation(LinearLayout.HORIZONTAL);
        TextView lb = makePadBtn("LB", BTN_LB, Ui.CARD, 13);
        leftTop.addView(lb, new LinearLayout.LayoutParams(Ui.dp(this, 92), Ui.dp(this, 34)));
        TextView l3 = makePadBtn("L3", BTN_L3, Ui.CARD2, 13);
        LinearLayout.LayoutParams l3lp = new LinearLayout.LayoutParams(Ui.dp(this, 92), Ui.dp(this, 34));
        l3lp.leftMargin = Ui.dp(this, 8);
        leftTop.addView(l3, l3lp);
        top.addView(leftTop, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.START | Gravity.CENTER_VERTICAL));

        LinearLayout centerTop = new LinearLayout(this);
        centerTop.setOrientation(LinearLayout.HORIZONTAL);
        centerTop.setGravity(Gravity.CENTER_VERTICAL);
        padBatt = Ui.pill(this, "--%", Ui.CARD2, Ui.SUB, 12);
        padBatt.setGravity(Gravity.CENTER);
        padBatt.setPadding(Ui.dp(this, 6), 0, Ui.dp(this, 6), 0);
        centerTop.addView(padBatt, new LinearLayout.LayoutParams(Ui.dp(this, 92), Ui.dp(this, 34)));
        padFsLand = makePadBtn("⛶ 退出", 0, Ui.CARD2, 12);
        padFsLand.setOnClickListener(vv -> togglePadFs(false));
        padFsLand.setPadding(Ui.dp(this, 6), 0, Ui.dp(this, 6), 0);
        LinearLayout.LayoutParams fslp = new LinearLayout.LayoutParams(Ui.dp(this, 92), Ui.dp(this, 34));
        fslp.leftMargin = Ui.dp(this, 8);
        centerTop.addView(padFsLand, fslp);

        // 手柄模式开关：安卓主机 / PC（Linux、浏览器）。两套描述符不同，切完要重连
        padModeBtn = makePadBtn(PadMode.isPc() ? "PC" : "安卓", 0, Ui.CARD2, 12);
        padModeBtn.setOnClickListener(vv -> {
            boolean pc = !PadMode.isPc();
            PadMode.set(this, pc);
            padModeBtn.setText(pc ? "PC" : "安卓");
            padSync();   // 立刻按新模式的字节重发一包，不用重连
            Toast.makeText(this, pc ? "已切到 PC 模式" : "已切到安卓模式",
                    Toast.LENGTH_SHORT).show();
        });
        LinearLayout.LayoutParams pmlp = new LinearLayout.LayoutParams(
                Ui.dp(this, 62), Ui.dp(this, 34));
        pmlp.leftMargin = Ui.dp(this, 8);
        centerTop.addView(padModeBtn, pmlp);

        // A/B 互换开关（Xbox ↔ Switch 丝印相反），只改报文字节，不用重连
        padAbBtn = makePadBtn("A/B", 0, Ui.CARD2, 12);
        padAbBtn.setOnClickListener(vv -> {
            AbSwap.set(this, !AbSwap.isOn());
            paintAbBtn();
            padSync();
        });
        LinearLayout.LayoutParams ablp = new LinearLayout.LayoutParams(
                Ui.dp(this, 62), Ui.dp(this, 34));
        ablp.leftMargin = Ui.dp(this, 8);
        centerTop.addView(padAbBtn, ablp);
        paintAbBtn();
        top.addView(centerTop, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.CENTER_HORIZONTAL | Gravity.CENTER_VERTICAL));

        LinearLayout rightTop = new LinearLayout(this);
        rightTop.setOrientation(LinearLayout.HORIZONTAL);
        TextView rb = makePadBtn("RB", BTN_RB, Ui.CARD, 13);
        TextView r3 = makePadBtn("R3", BTN_R3, Ui.CARD2, 13);
        LinearLayout.LayoutParams r3lp = new LinearLayout.LayoutParams(Ui.dp(this, 92), Ui.dp(this, 34));
        r3lp.rightMargin = Ui.dp(this, 8);
        rightTop.addView(r3, r3lp);
        rightTop.addView(rb, new LinearLayout.LayoutParams(Ui.dp(this, 92), Ui.dp(this, 34)));
        top.addView(rightTop, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.END | Gravity.CENTER_VERTICAL));

        v.addView(top, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 36)));

        // ---------------- 主体三列
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);

        // 扳机：竖直推子贴在左右边缘，上下滑动
        LinearLayout ltCol = new LinearLayout(this);
        ltCol.setOrientation(LinearLayout.VERTICAL);
        ltCol.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        ltCol.addView(makeTrigBtn("LT", 0, true, true),
                new LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 150)));
        LinearLayout.LayoutParams ltcp = new LinearLayout.LayoutParams(
                Ui.dp(this, 44), ViewGroup.LayoutParams.MATCH_PARENT);
        ltcp.topMargin = Ui.dp(this, 22);

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        left.addView(centerBlock(new StickView(this, padState, padSink, handler, 0, BTN_L3), stick),
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        left.addView(centerBlock(buildDpadBlock(dirBtn), cluster),
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout mid = new LinearLayout(this);
        mid.setOrientation(LinearLayout.VERTICAL);
        TouchpadView tp = new TouchpadView(this);
        tp.setSensitivity(sens);
        tp.setListener(new TouchpadView.Listener() {
            @Override
            public void onMove(float dx, float dy) {
                if (hid != null) hid.mouseMove(dx, dy);
            }

            @Override
            public void onLeftClick() {
                if (hid != null) hid.mouseClick(1);
            }

            @Override
            public void onDoubleClick() {
                if (hid != null) hid.mouseDoubleClick(1);
            }

            @Override
            public void onRightClick() {
                if (hid != null) hid.mouseClick(2);
            }

            @Override
            public void onScroll(int notches) {
                if (hid != null) hid.wheel(notches);
            }
        });
        // 触控板尽量占满中间列，上下各留一点余量
        LinearLayout tpWrap = new LinearLayout(this);
        tpWrap.setOrientation(LinearLayout.VERTICAL);
        tpWrap.addView(new View(this), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 0.4f));
        tpWrap.addView(tp, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 4.2f));
        tpWrap.addView(new View(this), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 0.4f));
        LinearLayout.LayoutParams tplp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        tplp.bottomMargin = Ui.dp(this, 8);
        mid.addView(tpWrap, tplp);

        // 主页：中间列底部，返回/开始正上方
        TextView padHome = makePadBtn("主页", BTN_GUIDE, Ui.CARD2, 12);
        LinearLayout.LayoutParams phlp = new LinearLayout.LayoutParams(
                Ui.dp(this, 92), Ui.dp(this, 34));
        phlp.gravity = Gravity.CENTER_HORIZONTAL;
        phlp.bottomMargin = Ui.dp(this, 6);
        mid.addView(padHome, phlp);

        // 底部一排只剩：返回 开始，居中
        LinearLayout midBottom = new LinearLayout(this);
        midBottom.setOrientation(LinearLayout.HORIZONTAL);
        midBottom.setGravity(Gravity.CENTER_HORIZONTAL);
        String[] midLabels = {"返回", "开始"};
        int[] midBits = {BTN_BACK, BTN_START};
        for (int i = 0; i < midLabels.length; i++) {
            TextView b = makePadBtn(midLabels[i], midBits[i], Ui.CARD2, 13);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    Ui.dp(this, 140), Ui.dp(this, 34));
            if (i > 0) blp.leftMargin = Ui.dp(this, 8);
            midBottom.addView(b, blp);
        }

        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        right.addView(centerBlock(buildFaceBlock(faceBtn), cluster),
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        right.addView(centerBlock(new StickView(this, padState, padSink, handler, 1, BTN_R3), stick),
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, 3.2f);
        llp.topMargin = Ui.dp(this, 6);
        row.addView(ltCol, ltcp);
        row.addView(left, llp);
        LinearLayout.LayoutParams mrlp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, 2.95f);
        mrlp.topMargin = Ui.dp(this, 6);
        mrlp.leftMargin = Ui.dp(this, 8);
        mrlp.rightMargin = Ui.dp(this, 8);
        row.addView(mid, mrlp);
        LinearLayout.LayoutParams rrlp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, 3.2f);
        rrlp.topMargin = Ui.dp(this, 6);
        row.addView(right, rrlp);

        LinearLayout rtCol = new LinearLayout(this);
        rtCol.setOrientation(LinearLayout.VERTICAL);
        rtCol.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        rtCol.addView(makeTrigBtn("RT", 1, false, true),
                new LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 150)));
        LinearLayout.LayoutParams rtcp = new LinearLayout.LayoutParams(
                Ui.dp(this, 44), ViewGroup.LayoutParams.MATCH_PARENT);
        rtcp.topMargin = Ui.dp(this, 22);
        row.addView(rtCol, rtcp);

        v.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // 底部按键行横跨整屏，和顶行 LB/RB 左右对齐
        LinearLayout.LayoutParams mblp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 34));
        mblp.leftMargin = Ui.dp(this, 90);
        mblp.rightMargin = Ui.dp(this, 90);
        mblp.topMargin = Ui.dp(this, 6);
        v.addView(midBottom, mblp);

        // 建好后立刻填一次电量
        Intent bi = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (bi != null) battRx.onReceive(this, bi);
        return v;
    }

    /** 扳机推子：手指按在条上哪就开多大，横向拖动跟随，松手停在原处 */

    /** vertical=true 时上下滑动：条顶为 0、条底为满 */
    private TriggerView makeTrigBtn(String label, final int idx, final boolean fromLeft, final boolean vertical) {
        TriggerView t = new TriggerView(this, label, fromLeft, vertical);
        trigViews[idx] = t;
        final int off = 7 + idx;   // 扳机轴在报文里的字节偏移（左 7、右 8）
        t.setOnTouchListener((vv, e) -> {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN || a == MotionEvent.ACTION_MOVE) {
                // 条 = 行程：底部为 0，越往上开度越大，手指在哪就是多少
                float p;
                if (vertical) {
                    p = (vv.getHeight() - e.getY()) / Math.max(1f, vv.getHeight());
                } else {
                    p = fromLeft ? (vv.getWidth() - e.getX()) / Math.max(1f, vv.getWidth())
                            : e.getX() / Math.max(1f, vv.getWidth());
                }
                if (p < 0f) p = 0f;
                if (p > 1f) p = 1f;
                synchronized (padState) {
                    padState[off] = (byte) Math.round(p * 255f);
                }
                t.setVal(Math.round(p * 255f));
                padSync();
            } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                releaseTrig(idx);
            }
            return true;
        });
        return t;
    }

    /** 松手：从当前开度快速回落，肉眼能看到退程 */
    private void releaseTrig(final int idx) {
        final int off = 7 + idx;
        int v;
        synchronized (padState) {
            v = padState[off] & 0xFF;
        }
        if (v <= 0) {
            synchronized (padState) {
                padState[off] = 0;
            }
            if (trigViews[idx] != null) trigViews[idx].setVal(0);
            padSync();
            return;
        }
        int nv = Math.max(0, v - 40);
        synchronized (padState) {
            padState[off] = (byte) nv;
        }
        if (trigViews[idx] != null) trigViews[idx].setVal(nv);
        padSync();
        handler.postDelayed(() -> releaseTrig(idx), 16);
    }
    /** 扳机条：圆角胶囊，按住时从一侧填满，文字带百分比开度 */
    /** 固定尺寸方块在格子里居中 */
    private FrameLayout centerBlock(View child, int sizeDp) {
        FrameLayout f = new FrameLayout(this);
        f.addView(child, new FrameLayout.LayoutParams(Ui.dp(this, sizeDp),
                Ui.dp(this, sizeDp), Gravity.CENTER));
        return f;
    }

    private FrameLayout buildDpadBlock(int btnDp) {
        FrameLayout dpad = new FrameLayout(this);
        dpadBtn(dpad, "▲", Gravity.TOP | Gravity.CENTER_HORIZONTAL, 0, btnDp);
        dpadBtn(dpad, "▼", Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL, 1, btnDp);
        dpadBtn(dpad, "◀", Gravity.START | Gravity.CENTER_VERTICAL, 2, btnDp);
        dpadBtn(dpad, "▶", Gravity.END | Gravity.CENTER_VERTICAL, 3, btnDp);
        return dpad;
    }

    private FrameLayout buildFaceBlock(int btnDp) {
        FrameLayout face = new FrameLayout(this);
        padFace(face, "Y", BTN_Y, Gravity.TOP | Gravity.CENTER_HORIZONTAL, Ui.CARD, btnDp);
        padFace(face, "B", BTN_B, Gravity.END | Gravity.CENTER_VERTICAL, Ui.CARD, btnDp);
        padFace(face, "A", BTN_A, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL, Ui.CARD, btnDp);
        padFace(face, "X", BTN_X, Gravity.START | Gravity.CENTER_VERTICAL, Ui.CARD, btnDp);
        return face;
    }

    private int shortSideDp() {
        android.util.DisplayMetrics m = getResources().getDisplayMetrics();
        return Math.round(Math.min(m.widthPixels, m.heightPixels) / m.density);
    }

    private static int clampInt(int v, int lo, int hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    /** 全屏手柄：横屏 + 隐藏头部、页签和系统栏，返回键先退全屏 */
    private void togglePadFs(boolean on) {
        padFullscreen = on;
        if (on) {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
            getWindow().setStatusBarColor(0x00000000);
            getWindow().setNavigationBarColor(0x00000000);
            setBars(false);
            if (headerBar != null) headerBar.setVisibility(View.GONE);
            if (tabBar != null) tabBar.setVisibility(View.GONE);
            if (rootBox != null) rootBox.requestApplyInsets();
        } else {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
            setBars(true);
            getWindow().setStatusBarColor(Ui.BAR);
            getWindow().setNavigationBarColor(Ui.BAR);
            if (headerBar != null) headerBar.setVisibility(View.VISIBLE);
            if (tabBar != null) tabBar.setVisibility(View.VISIBLE);
            if (rootBox != null) rootBox.requestApplyInsets();
            selectTab(0);
        }
        if (padFsLand != null) padFsLand.setText(on ? "⛶ 退出" : "⛶ 全屏");
        padReset();
    }

    private void setBars(boolean show) {
        Window w = getWindow();
        final int layout = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
        if (Build.VERSION.SDK_INT >= 30) {
            sysBars30(!show);
        } else if (show) {
            w.getDecorView().setSystemUiVisibility(layout);
        } else {
            w.getDecorView().setSystemUiVisibility(layout | View.SYSTEM_UI_FLAG_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        }
    }

    private int statusBarPx() {
        int id = getResources().getIdentifier("status_bar_height", "dimen", "android");
        return id > 0 ? getResources().getDimensionPixelSize(id) : Ui.dp(this, 26);
    }

    private int navBarPx() {
        int id = getResources().getIdentifier("navigation_bar_height", "dimen", "android");
        return id > 0 ? getResources().getDimensionPixelSize(id) : 0;
    }

    @android.annotation.TargetApi(30)
    private void sysBars30(boolean hide) {
        android.view.WindowInsetsController c = getWindow().getInsetsController();
        if (c == null) return;
        if (hide) {
            c.hide(android.view.WindowInsets.Type.systemBars());
            c.setSystemBarsBehavior(
                    android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        } else {
            c.show(android.view.WindowInsets.Type.systemBars());
        }
    }
    /** A/B 开关外观：打开时蓝底白字 */
    private void paintAbBtn() {
        if (padAbBtn == null) return;
        boolean on = AbSwap.isOn();
        padAbBtn.setBackground(Ui.round(on ? Ui.ACCENT : Ui.CARD2, 14, this));
        padAbBtn.setTextColor(on ? 0xFFFFFFFF : Ui.TEXT);
    }

    private TextView makePadBtn(String label, int bit, int color, float sp) {
        final GradientDrawable off = Ui.round(color, 14, this);
        final GradientDrawable on = Ui.round(Ui.ACCENT, 14, this);
        TextView t = Ui.pill(this, label, color, Ui.TEXT, sp);
        t.setGravity(Gravity.CENTER);
        t.setBackground(off);
        t.setOnTouchListener((vv, e) -> {
            if (bit == 0) return false;
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) {
                padButtons |= bit;
                t.setBackground(on);
                padSync();
            } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                padButtons &= ~bit;
                t.setBackground(off);
                padSync();
            }
            return true;
        });
        return t;
    }

    private void padFace(FrameLayout box, String label, int bit, int gravity, int color, int sizeDp) {
        final GradientDrawable off = Ui.round(color, 999, this);
        final GradientDrawable on = Ui.round(Ui.ACCENT, 999, this);
        TextView t = Ui.pill(this, label, color, Ui.TEXT, 15);
        t.setGravity(Gravity.CENTER);
        t.setBackground(off);
        t.setOnTouchListener((vv, e) -> {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) {
                padButtons |= bit;
                t.setBackground(on);
                padSync();
            } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                padButtons &= ~bit;
                t.setBackground(off);
                padSync();
            }
            return true;
        });
        box.addView(t, new FrameLayout.LayoutParams(
                Ui.dp(this, sizeDp), Ui.dp(this, sizeDp), gravity));
    }

    private void dpadBtn(FrameLayout box, String label, int gravity, final int dir, int sizeDp) {
        final GradientDrawable off = Ui.round(Ui.CARD, 12, this);
        final GradientDrawable on = Ui.round(Ui.ACCENT, 12, this);
        TextView t = Ui.pill(this, label, Ui.CARD, Ui.TEXT, 16);
        t.setGravity(Gravity.CENTER);
        t.setBackground(off);
        t.setOnTouchListener((vv, e) -> {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) {
                setHat(dir, true);
                t.setBackground(on);
                padHatSync();
            } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                setHat(dir, false);
                t.setBackground(off);
                padHatSync();
            }
            return true;
        });
        box.addView(t, new FrameLayout.LayoutParams(
                Ui.dp(this, sizeDp), Ui.dp(this, sizeDp), gravity));
    }

    private void setHat(int dir, boolean on) {
        if (dir == 0) hatUp = on;
        else if (dir == 1) hatDown = on;
        else if (dir == 2) hatLeft = on;
        else hatRight = on;
    }

    /** 屏幕摇杆：圆心到边缘映射成 0-255，单击摇杆算 L3/R3 */

    // ---------------------------------------------------------------- 遥控页

    private View buildRemotePanel() {
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);

        LinearLayout vol = new LinearLayout(this);
        vol.setOrientation(LinearLayout.HORIZONTAL);
        addRemoteBtn(vol, "音量 −", 1f, () -> hid.consumer(KeyMap.C_VOL_DN));
        addRemoteBtn(vol, "静音", 1f, () -> hid.consumer(KeyMap.C_MUTE));
        addRemoteBtn(vol, "音量 +", 1f, () -> hid.consumer(KeyMap.C_VOL_UP));
        v.addView(vol, rowLp(44));

        LinearLayout media = new LinearLayout(this);
        media.setOrientation(LinearLayout.HORIZONTAL);
        addRemoteBtn(media, "⏮", 1f, () -> hid.consumer(KeyMap.C_PREV));
        addRemoteBtn(media, "⏯", 1f, () -> hid.consumer(KeyMap.C_PLAY));
        addRemoteBtn(media, "⏭", 1f, () -> hid.consumer(KeyMap.C_NEXT));
        addRemoteBtn(media, "⏹", 1f, () -> hid.consumer(KeyMap.C_STOP));
        v.addView(media, rowLp(44));

        v.addView(buildDpad(), dpadLp(1f));

        LinearLayout nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        addRemoteBtn(nav, "主页", 1f, () -> hid.consumer(KeyMap.C_HOME));
        addRemoteBtn(nav, "返回", 1f, () -> hid.consumer(KeyMap.C_BACK));
        addRemoteBtn(nav, "菜单", 1f, () -> hid.consumer(KeyMap.C_MENU));
        addRemoteBtn(nav, "搜索", 1f, () -> hid.consumer(KeyMap.C_SEARCH));
        v.addView(nav, rowLp(44));

        LinearLayout pres = new LinearLayout(this);
        pres.setOrientation(LinearLayout.HORIZONTAL);
        addRemoteBtn(pres, "上一页", 1f, () -> hid.key(KeyMap.K_PGUP, 0));
        addRemoteBtn(pres, "下一页", 1f, () -> hid.key(KeyMap.K_PGDN, 0));
        addRemoteBtn(pres, "亮度 −", 1f, () -> hid.consumer(KeyMap.C_BRIGHT_DN));
        addRemoteBtn(pres, "亮度 +", 1f, () -> hid.consumer(KeyMap.C_BRIGHT_UP));
        v.addView(pres, rowLp(44));

        LinearLayout airKeys = new LinearLayout(this);
        airKeys.setOrientation(LinearLayout.HORIZONTAL);
        addRemoteBtn(airKeys, "左键", 1f, () -> hid.mouseClick(1));
        addRemoteBtn(airKeys, "右键", 1f, () -> hid.mouseClick(2));
        addRemoteBtn(airKeys, "滚轮 ↑", 1f, () -> hid.wheel(1));
        addRemoteBtn(airKeys, "滚轮 ↓", 1f, () -> hid.wheel(-1));
        airKeys.setVisibility(View.GONE);
        v.addView(airKeys, rowLp(50));
        airKeyRow = airKeys;

        airBtn = Ui.pill(this, "空中鼠标：关", Ui.CARD, Ui.TEXT, 12.5f);
        airBtn.setOnClickListener(v2 -> {
            if (airMouse) {
                stopAirMouse();
            } else {
                startAirMouse();
            }
        });
        v.addView(airBtn, rowLp(44));

        return v;
    }

    private void updateHostRow(int leds, int proto, boolean susp, int mtu, String phy, boolean bonded) {
        if (hostRow == null) return;
        if (!hid.isConnected()) {
            hostRow.setVisibility(View.GONE);
            return;
        }
        SpannableStringBuilder sb = new SpannableStringBuilder();
        led(sb, "数字", (leds & 1) != 0);
        sb.append(' ');
        led(sb, "大写", (leds & 2) != 0);
        sb.append(' ');
        led(sb, "滚动", (leds & 4) != 0);
        int st = sb.length();
        sb.append(" · ").append(proto == 0 ? "Boot" : "Report");
        if (mtu > 0) sb.append(" · MTU").append(String.valueOf(mtu));
        if (phy != null) sb.append(" · ").append(phy);
        if (bonded) sb.append(" · 加密");
        if (susp) sb.append(" · 休眠");
        sb.setSpan(new ForegroundColorSpan(Ui.SUB), st, sb.length(),
                Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        hostRow.setText(sb);
        hostRow.setVisibility(View.VISIBLE);
    }

    /** 一个灯：亮着用绿色实心点，灭的用灰色空心点 */
    private void led(SpannableStringBuilder sb, String name, boolean on) {
        int st = sb.length();
        sb.append(on ? "●" : "○").append(name);
        sb.setSpan(new ForegroundColorSpan(on ? Ui.GOOD : Ui.HINT), st, sb.length(),
                Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    private LinearLayout.LayoutParams rowLp(int heightDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, heightDp));
        lp.topMargin = Ui.dp(this, 6);
        return lp;
    }

    private LinearLayout.LayoutParams dpadLp(float weight) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, weight);
        lp.topMargin = Ui.dp(this, 6);
        return lp;
    }

    private void addRemoteBtn(LinearLayout row, String label, float weight, Runnable r) {
        TextView t = Ui.pill(this, label, Ui.CARD, Ui.TEXT, 12.5f);
        t.setOnClickListener(v -> r.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, weight);
        lp.rightMargin = Ui.dp(this, 6);
        row.addView(t, lp);
    }

    private View buildDpad() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(Ui.round(Ui.CARD, 14, this));
        box.setPadding(Ui.dp(this, 10), Ui.dp(this, 10), Ui.dp(this, 10), Ui.dp(this, 10));

        box.addView(dpadRow(null, "↑", KeyMap.K_UP, false, null));
        box.addView(dpadRow("←", "OK", KeyMap.K_ENTER, true, "→"));
        box.addView(dpadRow(null, "↓", KeyMap.K_DOWN, false, null));
        return box;
    }

    private View dpadRow(String left, String mid, int midUsage, boolean accent, String right) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);

        row.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        row.addView(dpadCell(left, 1f, -1, false));
        row.addView(dpadCell(mid, 1.2f, midUsage, accent));
        row.addView(dpadCell(right, 1f, -1, false));
        return row;
    }

    /** label 为空即占位；usage < 0 时按箭头方向自动取键码 */
    private View dpadCell(String label, float weight, int usage, boolean accent) {
        TextView t;
        if (label == null) {
            t = Ui.text(this, "", 12, Ui.TEXT, false);
        } else {
            t = Ui.pill(this, label, accent ? Ui.ACCENT : Ui.CARD2,
                    accent ? 0xFFFFFFFF : Ui.TEXT, accent ? 14 : 17);
            if (usage < 0) {
                usage = label.equals("↑") ? KeyMap.K_UP
                        : label.equals("↓") ? KeyMap.K_DOWN
                        : label.equals("←") ? KeyMap.K_LEFT : KeyMap.K_RIGHT;
            }
            final int u = usage;
            t.setOnClickListener(v -> hid.key(u, 0));
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, weight);
        lp.leftMargin = Ui.dp(this, 4);
        lp.rightMargin = Ui.dp(this, 4);
        lp.topMargin = Ui.dp(this, 4);
        lp.bottomMargin = Ui.dp(this, 4);
        t.setLayoutParams(lp);
        t.setGravity(Gravity.CENTER);
        return t;
    }

    // ================================================================ 蓝牙 / 状态

    /** 注册被旧进程占用时的两个动作：重试 / 去蓝牙设置关一下 */
    private void showErrorActions() {
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        final Dialog[] ref = new Dialog[1];

        TextView retry = listRow("重新注册", false);
        retry.setOnClickListener(v -> {
            if (ref[0] != null) ref[0].dismiss();
            hid.retry();
        });
        body.addView(retry);

        TextView settings = listRow("打开蓝牙设置（关一下再打开）", false);
        settings.setOnClickListener(v -> {
            if (ref[0] != null) ref[0].dismiss();
            try {
                startActivity(new Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS));
            } catch (Exception e) {
                toast("无法打开蓝牙设置");
            }
        });
        body.addView(settings);

        TextView cancel = listRow("取消", true);
        cancel.setOnClickListener(v -> {
            if (ref[0] != null) ref[0].dismiss();
        });
        body.addView(cancel);

        ref[0] = showSheet("HID 注册被占用", body);
    }

    private void requestPermsIfNeeded() {
        if (Build.VERSION.SDK_INT >= 31) {
            String[] ps = {Manifest.permission.BLUETOOTH_CONNECT,
                    Manifest.permission.BLUETOOTH_SCAN};
            List<String> need = new ArrayList<>();
            for (String p : ps) {
                if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) need.add(p);
            }
            if (!need.isEmpty()) {
                requestPermissions(need.toArray(new String[0]), REQ_PERM);
            }
        }
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        super.onRequestPermissionsResult(req, perms, res);
        if (req == REQ_PERM) {
            hydStart();
        }
    }

    private void hydStart() {
        hid.start();
        refreshStatus();
    }

    private boolean ensureBtReady() {
        BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
        if (a == null) {
            toast("本机没有蓝牙模块");
            return false;
        }
        if (Build.VERSION.SDK_INT >= 31
                && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermsIfNeeded();
            return false;
        }
        if (!a.isEnabled()) {
            startActivityForResult(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE), REQ_ENABLE);
            return false;
        }
        return true;
    }

    private void onConnectClick() {
        if (hid.isConnected()) {
            hid.disconnect();
            return;
        }
        if (!ensureBtReady()) return;
        if (hid.getState() == HidController.ST_READY) {
            List<BluetoothDevice> bonded = hid.bondedDevices();
            if (bonded.isEmpty()) {
                toast("先在主机蓝牙里配对「" + HidController.deviceName() + "」");
                return;
            }
            showHostPicker(bonded);
        } else {
            hid.start();
        }
    }

    private void showHostPicker(List<BluetoothDevice> bonded) {
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);

        ScrollView sv = new ScrollView(this);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        sv.addView(list);
        body.addView(sv);

        final Dialog[] ref = new Dialog[1];

        TextView last = listRow("连接上次的主机", false);
        last.setOnClickListener(v -> {
            hid.connectLastOrFirst();
            if (ref[0] != null) ref[0].dismiss();
        });
        list.addView(last);

        for (BluetoothDevice d : bonded) {
            TextView row = listRow(deviceName(d), false);
            row.setOnClickListener(v -> {
                hid.connectTo(d, false);
                if (ref[0] != null) ref[0].dismiss();
            });
            list.addView(row);
        }

        TextView cancel = listRow("取消", true);
        cancel.setOnClickListener(v -> {
            if (ref[0] != null) ref[0].dismiss();
        });
        body.addView(cancel);

        ref[0] = showSheet("选择要控制的主机", body);
    }

    private TextView listRow(String label, boolean dim) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextSize(14);
        t.setTextColor(dim ? Ui.SUB : Ui.TEXT);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding(Ui.dp(this, 14), Ui.dp(this, 13), Ui.dp(this, 14), Ui.dp(this, 13));
        t.setBackground(Ui.ripple(this, Ui.CARD, 11));
        t.setClickable(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = Ui.dp(this, 6);
        t.setLayoutParams(lp);
        return t;
    }

    // ================================================================ 设置

    private void showSettings() {
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        final Dialog[] ref = new Dialog[1];

        // 连接方式：BLE HOGP（顺滑）/ 经典蓝牙（兼容老主机）
        LinearLayout trans = new LinearLayout(this);
        trans.setOrientation(LinearLayout.HORIZONTAL);
        String[] trs = {"BLE HOGP", "经典蓝牙"};
        for (int i = 0; i < trs.length; i++) {
            final int m = i;
            boolean on = hid.getTransportMode() == m;
            TextView t = Ui.pill(this, trs[i], on ? Ui.ACCENT : Ui.CARD,
                    on ? 0xFFFFFFFF : Ui.SUB, 12);
            t.setOnClickListener(x -> {
                if (ref[0] != null) ref[0].dismiss();
                if (hid.getTransportMode() != m) {
                    hid.setTransportMode(m);
                    toast(m == HidController.TR_CLASSIC
                            ? "已切到经典蓝牙：主机上要重新配对「" + HidController.deviceName() + "」"
                            : "已切回 BLE HOGP，等主机来连");
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                    Ui.dp(this, 36), 1f);
            if (i != trs.length - 1) lp.rightMargin = Ui.dp(this, 6);
            trans.addView(t, lp);
        }
        v.addView(trans);

        LinearLayout appearance = new LinearLayout(this);
        appearance.setOrientation(LinearLayout.HORIZONTAL);
        String[] modes = {"跟随系统", "浅色", "深色"};
        for (int i = 0; i < modes.length; i++) {
            final int mode = i;
            boolean on = themeMode == mode;
            TextView t = Ui.pill(this, modes[i], on ? Ui.ACCENT : Ui.CARD,
                    on ? 0xFFFFFFFF : Ui.SUB, 12);
            t.setOnClickListener(x -> {
                if (ref[0] != null) ref[0].dismiss();
                setThemeMode(mode);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                    Ui.dp(this, 36), 1f);
            if (i != modes.length - 1) lp.rightMargin = Ui.dp(this, 6);
            appearance.addView(t, lp);
        }
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        alp.topMargin = Ui.dp(this, 8);
        v.addView(appearance, alp);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(Ui.text(this, "指针灵敏度", 13, Ui.TEXT, false),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final TextView val = Ui.text(this, String.format("%.1fx", sens), 13, Ui.ACCENT, true);
        head.addView(val);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.topMargin = Ui.dp(this, 14);
        v.addView(head, hlp);

        SeekBar sb = new SeekBar(this);
        sb.setMax(26);
        sb.setProgress(Math.round((sens - 0.4f) / 0.1f));
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int progress, boolean fromUser) {
                val.setText(String.format("%.1fx", 0.4f + progress * 0.1f));
            }

            @Override
            public void onStartTrackingTouch(SeekBar s) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar s) {
            }
        });
        v.addView(sb);

        LinearLayout airHead = new LinearLayout(this);
        airHead.setOrientation(LinearLayout.HORIZONTAL);
        airHead.setGravity(Gravity.CENTER_VERTICAL);
        airHead.addView(Ui.text(this, "空中鼠标", 13, Ui.TEXT, false),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams ahlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ahlp.topMargin = Ui.dp(this, 14);
        v.addView(airHead, ahlp);

        LinearLayout airRow = new LinearLayout(this);
        airRow.setOrientation(LinearLayout.HORIZONTAL);
        String[] airLabels = {
                airInvert ? "左右反转：开" : "左右反转：关",
                airTilt ? "模式：倾斜" : "模式：陀螺仪"};
        for (int i = 0; i < airLabels.length; i++) {
            final int idx = i;
            boolean on = idx == 0 ? airInvert : airTilt;
            TextView t = Ui.pill(this, airLabels[i], on ? Ui.ACCENT : Ui.CARD,
                    on ? 0xFFFFFFFF : Ui.SUB, 12);
            t.setOnClickListener(x -> {
                if (idx == 0) {
                    airInvert = !airInvert;
                    prefs.sp.edit().putBoolean("air_invert", airInvert).apply();
                } else {
                    airTilt = !airTilt;
                    prefs.sp.edit().putBoolean("air_tilt", airTilt).apply();
                    if (airMouse) {
                        stopAirMouse();
                        startAirMouse();
                    }
                }
                boolean now = idx == 0 ? airInvert : airTilt;
                t.setText(idx == 0
                        ? (airInvert ? "左右反转：开" : "左右反转：关")
                        : (airTilt ? "模式：倾斜" : "模式：陀螺仪"));
                t.setBackground(Ui.ripple(this, now ? Ui.ACCENT : Ui.CARD, 11));
                t.setTextColor(now ? 0xFFFFFFFF : Ui.SUB);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                    Ui.dp(this, 36), 1f);
            if (i != airLabels.length - 1) lp.rightMargin = Ui.dp(this, 6);
            airRow.addView(t, lp);
        }
        v.addView(airRow);

        TextView note = Ui.text(this,
                "中文无法通过 HID 直接发送（要用主机自己的输入法），键盘页只支持英文、数字与符号。",
                11.5f, Ui.SUB, false);
        note.setLineSpacing(Ui.dp(this, 3), 1f);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.topMargin = Ui.dp(this, 8);
        v.addView(note, nlp);

        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 42));
        blp.topMargin = Ui.dp(this, 6);

        TextView cancel = Ui.pill(this, "取消", Ui.CARD, Ui.SUB, 13);
        cancel.setOnClickListener(x -> {
            if (ref[0] != null) ref[0].dismiss();
        });
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        clp.rightMargin = Ui.dp(this, 8);
        btns.addView(cancel, clp);

        TextView ok = Ui.pill(this, "完成", Ui.ACCENT, 0xFFFFFFFF, 13);
        ok.setOnClickListener(x -> {
            sens = 0.4f + sb.getProgress() * 0.1f;
            prefs.sp.edit().putFloat("sens", sens).apply();
            if (pad != null) pad.setSensitivity(sens);
            if (ref[0] != null) ref[0].dismiss();
        });
        btns.addView(ok, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        v.addView(btns, blp);

        ref[0] = showSheet("设置", v);
    }

    /** 统一风格的深色底部式弹窗 */
    private Dialog showSheet(String title, View body) {
        Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(Ui.round(Ui.SHEET, 18, this));
        int p = Ui.dp(this, 18);
        box.setPadding(p, Ui.dp(this, 16), p, Ui.dp(this, 12));
        box.addView(Ui.text(this, title, 15.5f, Ui.TEXT, true));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = Ui.dp(this, 10);
        box.addView(body, blp);
        d.setContentView(box);
        d.show();
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(0));
            w.setLayout((int) (getResources().getDisplayMetrics().widthPixels * 0.88f),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        return d;
    }

    private String deviceName(BluetoothDevice d) {
        try {
            String n = d.getName();
            return n == null || n.isEmpty() ? d.getAddress() : n;
        } catch (SecurityException e) {
            return "未知设备";
        }
    }

    private void requestDiscoverable() {
        if (!ensureBtReady()) return;
        Intent i = new Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE);
        i.putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 300);
        startActivityForResult(i, REQ_DISCOVER);
        toast("本机 5 分钟内可被搜索，去主机蓝牙里配对「" + HidController.deviceName() + "」");
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_ENABLE) {
            hydStart();
        }
    }

    @Override
    public void onStatusChanged() {
        runOnUiThread(this::refreshStatus);
    }

    private void refreshStatus() {
        if (tvStatus == null) return;
        int st = hid.getState();
        int color;
        String label;
        switch (st) {
            case HidController.ST_UNSUPPORTED:
                color = Ui.BAD;
                label = "不支持";
                break;
            case HidController.ST_NO_PERM:
                color = Ui.BAD;
                label = "缺权限";
                break;
            case HidController.ST_REGISTERING:
                color = Ui.WARN;
                label = "正在注册…";
                break;
            case HidController.ST_READY:
                color = Ui.ACCENT;
                label = "已就绪";
                break;
            case HidController.ST_CONNECTED:
                color = Ui.GOOD;
                label = "已连接";
                break;
            case HidController.ST_ERROR:
                color = Ui.BAD;
                label = "出错";
                break;
            default:
                color = Ui.SUB;
                label = "未启用";
        }
        dotBg.setColor(color);
        tvStatus.setText(hid.isConnected() ? "已连接 · " + hid.getHostName() : label);
        String msg = hid.getMessage();
        boolean duplicate = hid.isConnected() && msg != null && msg.startsWith("已连接");
        tvHint.setText(msg);
        // 正常连接时不重复显示一行小字，只有出错/提示才露出来
        tvHint.setVisibility(duplicate || msg == null || msg.isEmpty()
                ? View.GONE : View.VISIBLE);
        btnConnect.setText(hid.isConnected() ? "断开" : "连接");
    }

    // ================================================================ 空中鼠标

    private void startAirMouse() {
        if (sm == null) {
            toast("本机没有传感器");
            return;
        }
        Sensor s;
        if (airTilt) {
            // 水平仪的做法：只用重力方向算倾角。不碰磁力计，所以没有粗刻度、不漂，
            // 200Hz 上来就是一条连续曲线
            tiltUseRv = false;
            s = sm.getDefaultSensor(Sensor.TYPE_GRAVITY);
            if (s == null) s = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        } else {
            tiltUseRv = false;
            s = sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE);
        }
        if (s == null) {
            toast(airTilt ? "本机没有姿态传感器" : "本机没有陀螺仪");
            return;
        }
        if (!sensThreadReady()) return;
        sm.registerListener(this, s, SensorManager.SENSOR_DELAY_FASTEST, sensHandler);
        airMouse = true;
        lastGyroNs = 0;
        lastTiltNs = 0;
        fgx = 0f;
        fgy = 0f;
        fax = 0f;
        fay = 0f;
        mvX = 0f;
        mvY = 0f;
        ancX = 0f;
        ancY = 0f;
        calN = 0;
        q0Ok = false;
        calSx = 0f;
        calSy = 0f;
        if (airBtn != null) {
            airBtn.setText("空中鼠标：开");
            airBtn.setTextColor(Ui.ACCENT);
        }
        if (airKeyRow != null) airKeyRow.setVisibility(View.VISIBLE);
        android.util.Log.d("HIDPAD", "air on tilt=" + airTilt + " rv=" + tiltUseRv
                + " conn=" + hid.isConnected() + " sens=" + sens);
        newMoveSource();
        // 开空中鼠标时先把光标归位到屏幕中央，免得跑到角落里找不着
        if (hid.isConnected()) {
            hid.recenter(prefs.sp.getInt("screen_w", 1920), prefs.sp.getInt("screen_h", 1080));
        }
    }

    private void stopAirMouse() {
        if (sm != null && airMouse) {
            sm.unregisterListener(this);
        }
        hid.setMoveSource(null);
        mvX = 0f;
        mvY = 0f;
        airMouse = false;
        if (airBtn != null) {
            airBtn.setText("空中鼠标：关");
            airBtn.setTextColor(Ui.TEXT);
        }
        if (airKeyRow != null) airKeyRow.setVisibility(View.GONE);
    }

    @Override
    public void onSensorChanged(SensorEvent e) {
        if (!airMouse || !hid.isConnected()) return;
        if (!airTilt) {
            onGyro(e);
            return;
        }
        if (tiltUseRv) {
            onRv(e.values);
        } else {
            float[] v = e.values;
            onTilt(e.timestamp, v[0], v[1], v.length > 2 ? v[2] : 0f);
        }
    }

    /**
     * 体感游戏那套：记住中立姿态，每帧只算「相对中立姿态转了多少度」。
     * 这样不管平放还是竖握，左摆就是左、前压就是前，而且角度是线性的（1° 对应固定位移）。
     */
    private void onRv(float[] q) {
        float n = (float) Math.sqrt(q[0] * q[0] + q[1] * q[1] + q[2] * q[2] + q[3] * q[3]);
        if (n <= 0f) return;
        float x = q[0] / n, y = q[1] / n, z = q[2] / n, w = q[3] / n;
        if (!q0Ok) {
            calN++;
            if (calN < 10) return;
            q0[0] = x;
            q0[1] = y;
            q0[2] = z;
            q0[3] = w;
            q0Ok = true;
            return;
        }
        // q_rel = conj(q0) * q
        float x0 = -q0[0], y0 = -q0[1], z0 = -q0[2], w0 = q0[3];
        tmpQ[0] = w0 * x + x0 * w + y0 * z - z0 * y;
        tmpQ[1] = w0 * y - x0 * z + y0 * w + z0 * x;
        tmpQ[2] = w0 * z + x0 * y - y0 * x + z0 * w;
        tmpQ[3] = w0 * w - x0 * x - y0 * y - z0 * z;
        // 直接用四元数分量取绕三个世界轴转了多少度，避开 getOrientation 的万向节锁
        float yawDeg = (float) Math.toDegrees(2 * Math.atan2(tmpQ[2], tmpQ[3]));   // 绕竖直轴：平放左右摆
        float rollDeg = (float) Math.toDegrees(2 * Math.atan2(tmpQ[1], tmpQ[3]));  // 绕前后轴：竖握左右歪
        float pitchDeg = (float) Math.toDegrees(2 * Math.atan2(tmpQ[0], tmpQ[3])); // 绕左右轴：前后压
        if ((dbgN++ & 31) == 0) {
            android.util.Log.d("HIDPAD", "rv yaw=" + (int) yawDeg + " roll=" + (int) rollDeg
                    + " pitch=" + (int) pitchDeg + " mv=" + (int) mvX + "," + (int) mvY);
        }
        // 左右用「方位角」：手平着左右摆就是这个角在变
        float lrDeg = yawDeg;
        // 明显换姿势（放下/拿起/翻转）就重新取中立位，免得之后一直偏
        if (Math.abs(lrDeg) > 70f || Math.abs(pitchDeg) > 70f) {
            q0Ok = false;
            calN = 0;
            fax = 0f;
            fay = 0f;
            ancX = 0f;
            ancY = 0f;
            return;
        }
        onTiltDeg(lrDeg, -pitchDeg);
    }

    /** 相对中立姿态的角度（度）→ 位移增量 */
    private void onTiltDeg(float rollDeg, float pitchDeg) {
        fax += (rollDeg - fax) * 0.35f;   // 方位角带磁力计量化，滤得重一点才不台阶
        fay += (pitchDeg - fay) * 0.6f;
        if (Math.abs(fax) < 0.3f) fax = 0f;
        if (Math.abs(fay) < 0.3f) fay = 0f;
        if (fax == 0f && fay == 0f) return;
        float k = 40f * sens;
        float sx = airInvert ? 1f : -1f;
        float ax = 0f, ay = 0f;
        if (fax != 0f) ax = tiltStep(Math.abs(fax), fax, true, k * sx, 0.3f);
        if (fay != 0f) ay = tiltStep(Math.abs(fay), fay, false, k, 0.3f);
        if (ax != 0f || ay != 0f) {
            synchronized (mvLock) {
                mvX += ax;
                mvY += ay;
            }
            hid.touchTx();   // 唤醒发送循环，让它按自己的节拍来取
        }
    }

    /** 陀螺仪模式：手腕水平左右转 = 光标左右，前后倾 = 上下 */
    private void onGyro(SensorEvent e) {
        long now = e.timestamp;
        if (lastGyroNs == 0) {
            lastGyroNs = now;
            return;
        }
        float dt = (now - lastGyroNs) / 1_000_000_000f;
        lastGyroNs = now;
        if (dt <= 0 || dt > 0.15f) return;
        // 一阶低通 + 静止死区，抑制抖动和漂移
        fgx += (e.values[0] - fgx) * 0.3f;
        fgy += (e.values[1] - fgy) * 0.3f;
        if (Math.abs(fgx) < 0.02f) fgx = 0f;
        if (Math.abs(fgy) < 0.02f) fgy = 0f;
        if (fgx == 0f && fgy == 0f) return;
        float k = 780f * sens;
        float sx = airInvert ? -1f : 1f;
        hid.mouseMove(sx * fgy * k * dt, -fgx * k * dt);
    }

    /** 水平仪算法：直接用重力方向算「朝哪边偏了多少度」，不带磁力计 */
    private void onTilt(long now, float gx, float gy, float gz) {
        float rollDeg = (float) Math.toDegrees(Math.atan2(gx, gz));
        float pitchDeg = (float) Math.toDegrees(Math.atan2(-gy, Math.sqrt(gx * gx + gz * gz)));
        if (calN < 12) {
            calSx += rollDeg;
            calSy += pitchDeg;
            calN++;
            if (calN == 12) {
                calX = calSx / 12f;
                calY = calSy / 12f;
            }
            return;
        }
        float dr = norm180(rollDeg - calX);
        float dp = norm180(pitchDeg - calY);
        // 换姿势（抬起/放下/对着别处）就以当前姿态为新的水平位，光标不会一路飞走
        if (Math.abs(dr) > 60f || Math.abs(dp) > 60f) {
            calX = rollDeg;
            calY = pitchDeg;
            angX = 0f;
            angY = 0f;
            return;
        }
        angX += (dr - angX) * 0.35f;
        angY += (dp - angY) * 0.35f;
        if (Math.abs(angX) < 1.5f) angX = 0f;   // 死区：手放着不动就绝不飘
        if (Math.abs(angY) < 1.5f) angY = 0f;
        if (angX != 0f || angY != 0f) hid.touchTx();   // 一有倾斜就唤醒发送循环
        if ((dbgN++ & 31) == 0) {
            android.util.Log.d("HIDPAD", "grav dr=" + (int) dr + " dp=" + (int) dp
                    + " ang=" + (int) angX + "," + (int) angY);
        }
    }

    private static float norm180(float a) {
        while (a > 180f) a -= 360f;
        while (a < -180f) a += 360f;
        return a;
    }

    /** 返回本次应走的像素；回程只更新锚点返回 0 */
    private float tiltStep(float abs, float raw, boolean isX, float k, float dead) {
        float anc = isX ? ancX : ancY;
        float out = 0f;
        if (abs > anc && abs - anc > dead) {
            out = (abs - anc) * k * (raw > 0 ? 1f : -1f);
            anc = abs;
        } else {
            anc = abs;
        }
        if (isX) ancX = anc;
        else ancY = anc;
        return out;
    }

    /** 位移源：跟着发送节拍按「角速度→速度」算，输出小数像素，由发送端自己累积取整 */
    private void newMoveSource() {
        lastPullNs = 0L;
        hid.setMoveSource((out, maxStep) -> {
            out[0] = 0f;
            out[1] = 0f;
            if (!airMouse || !airTilt) return;
            long now = System.nanoTime();
            if (lastPullNs == 0L) {
                lastPullNs = now;
                return;
            }
            float dt = (now - lastPullNs) / 1_000_000_000f;
            lastPullNs = now;
            if (dt <= 0f || dt > 0.06f) return;
            float ax = angX, ay = angY;   // 度
            if (ax == 0f && ay == 0f) return;
            // 倾多少走多快：小角度慢、大角度快，回正立刻停。平方曲线让微调不飘
            float kv = 14f * sens;
            float dirX = airInvert ? 1f : -1f;
            float vx = dirX * ax * Math.abs(ax) * kv;
            float vy = ay * Math.abs(ay) * kv;
            final float cap = 1300f;
            if (vx > cap) vx = cap;
            else if (vx < -cap) vx = -cap;
            if (vy > cap) vy = cap;
            else if (vy < -cap) vy = -cap;
            out[0] = vx * dt;
            out[1] = vy * dt;
        });
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    @Override
    public void onBackPressed() {
        if (padFullscreen) {
            togglePadFs(false);
            return;
        }
        if (tabIndex != 0) {
            selectTab(0);
            return;
        }
        super.onBackPressed();
    }
}
