package com.yaa3327.hidpad;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Handler;
import android.view.MotionEvent;
import android.view.View;

/** 自绘摇杆：拖动写两个 16 位轴值，轻点触发 L3/R3，由宿主负责上报 */
class StickView extends View {

    /** 宿主回调：轴值变了要发报文；轻点要按下/释放摇杆键 */
    interface Sink {
        void sync();

        void click(int bit, boolean down);
    }

    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** 轴数据在报文里的起始字节：0 号轴从第 3 字节起，每个轴占 2 字节 */
    private final int off, clickBit;
    private final byte[] state;
    private final Sink sink;
    private final Handler handler;
    private float cx, cy, rad, hx, hy, dragMax;

    StickView(Context c, byte[] state, Sink sink, Handler handler, int axisIndex, int clickBit) {
        super(c);
        this.state = state;
        this.sink = sink;
        this.handler = handler;
        // 每个摇杆占 2 字节（X、Y 各 1 字节），左摇杆在 3、右摇杆在 5
        this.off = 3 + axisIndex * 2;
        this.clickBit = clickBit;
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(Ui.dp(c, 2));
        ring.setColor(Ui.STROKE);
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(Ui.CARD);
        dot.setStyle(Paint.Style.FILL);
        dot.setColor(Ui.ACCENT);
    }

    private static void putShort(byte[] b, int off, int v) {
        b[off] = (byte) (v & 0xFF);
        b[off + 1] = (byte) ((v >> 8) & 0xFF);
    }

    private void measureCircle() {
        cx = getWidth() / 2f;
        cy = getHeight() / 2f;
        rad = Math.min(getWidth(), getHeight()) / 2f - Ui.dp(getContext(), 8);
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        measureCircle();
    }

    @Override
    protected void onDraw(Canvas c) {
        measureCircle();
        c.drawCircle(cx, cy, rad, fill);
        c.drawCircle(cx, cy, rad, ring);
        c.drawCircle(cx, cy, rad * 0.88f, ring);
        c.drawCircle(cx + hx, cy + hy, rad * 0.33f, dot);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN || a == MotionEvent.ACTION_MOVE) {
            if (rad <= 0) measureCircle();
            float dx = e.getX() - cx, dy = e.getY() - cy;
            float len = (float) Math.hypot(dx, dy);
            float lim = rad * 0.86f;
            dragMax = Math.max(dragMax, len);
            if (len > lim && len > 0) {
                dx = dx / len * lim;
                dy = dy / len * lim;
            }
            hx = dx;
            hy = dy;
            float nx = lim > 0 ? dx / lim : 0;
            float ny = lim > 0 ? dy / lim : 0;
            if (Math.abs(nx) < 0.06f) nx = 0;
            if (Math.abs(ny) < 0.06f) ny = 0;
            synchronized (state) {
                // 轴是 0..255 无符号，128 是中心，正向最多到 255
                state[off] = (byte) Math.round(128f + nx * 127f);
                // 屏幕往下为正，轴约定向下为正值，直接照 ny 写
                state[off + 1] = (byte) Math.round(128f + ny * 127f);
            }
            sink.sync();
            invalidate();
            return true;
        }
        if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
            hx = hy = 0;
            synchronized (state) {
                state[off] = (byte) 128;
                state[off + 1] = (byte) 128;
            }
            boolean tap = dragMax < Ui.dp(getContext(), 10);
            dragMax = 0;
            if (tap && clickBit != 0) {
                sink.click(clickBit, true);
                handler.postDelayed(() -> sink.click(clickBit, false), 60);
            }
            sink.sync();
            invalidate();
            return true;
        }
        return true;
    }
}
