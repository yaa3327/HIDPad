package com.yaa3327.hidpad;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.bluetooth.BluetoothAdapter;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.IBinder;

/**
 * 前台服务：让 HID 注册在退到后台、锁屏时继续存活。
 * 进程被系统回收后重新拉起也能恢复注册（服务 START_STICKY）。
 * 另外监听蓝牙开关：开机时蓝牙晚于本服务就绪，等它打开后自动重新注册。
 */
public class HidService extends Service implements HidController.Listener {

    private static final String CHANNEL = "hidpad_service";
    private static final int NOTI_ID = 1001;

    private HidController hid;
    private boolean receiverOn;

    private final BroadcastReceiver btReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent intent) {
            if (BluetoothAdapter.ACTION_STATE_CHANGED.equals(intent.getAction())) {
                int st = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1);
                if (st == BluetoothAdapter.STATE_ON && hid != null) hid.start();
            }
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        createChannel();
        hid = HidController.get(this);
        hid.addListener(this);
        startForeground(NOTI_ID, buildNotification());
        try {
            IntentFilter f = new IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED);
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(btReceiver, f, Context.RECEIVER_NOT_EXPORTED);
            } else {
                registerReceiver(btReceiver, f);
            }
            receiverOn = true;
        } catch (Exception ignored) {
        }
        hid.start();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (hid != null) hid.start();
        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        if (receiverOn) {
            try {
                unregisterReceiver(btReceiver);
            } catch (Exception ignored) {
            }
            receiverOn = false;
        }
        if (hid != null) {
            hid.removeListener(this);
            hid.stop();
        }
        super.onDestroy();
    }

    @Override
    public void onStatusChanged() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) nm.notify(NOTI_ID, buildNotification());
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) {
                NotificationChannel ch = new NotificationChannel(CHANNEL, "输入设备服务",
                        NotificationManager.IMPORTANCE_LOW);
                ch.setShowBadge(false);
                nm.createNotificationChannel(ch);
            }
        }
    }

    private Notification buildNotification() {
        String text;
        if (hid != null && hid.isConnected()) {
            text = "已连接 " + hid.getHostName();
        } else if (hid != null) {
            text = hid.getMessage();
        } else {
            text = "正在准备…";
        }
        PendingIntent pi = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL)
                : new Notification.Builder(this);
        return b.setSmallIcon(R.drawable.ic_stat)
                .setContentTitle("万能输入")
                .setContentText(text)
                .setOngoing(true)
                .setShowWhen(false)
                .setContentIntent(pi)
                .build();
    }
}
