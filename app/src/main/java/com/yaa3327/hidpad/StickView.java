package com.yaa3327.hidpad;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Handler;
import android.view.MotionEvent;
import android.view.View;

/** 自绘摇杆：拖动写两个轴值，轻点触发 L3/R3，由宿主负责上报 */
class StickView extends View {

    /** 宿主回调：轴值变了要发报文；轻点要按下/释放摇杆键 */
    interface Sink {
        void sync();

        void click(int bit, boolean down);
    }

    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int ix, iy, clickBit;
    private final byte[] state;
    private final Sink sink;
    private final Handler handler;
    private float cx, cy, rad, hx, hy, dragMax;

    StickView(Context c, byte[] state, Sink sink, Handler handler, int ix, int iy, int clickBit) {
        super(c);
        this.state = state;
        this.sink = sink;
        this.handler = handler;
        this.ix = ix;
        this.iy = iy;
        this.clickBit = clickBit;
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(Ui.dp(c, 2));
        ring.setColor(Ui.STROKE);
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(Ui.CARD);
        dot.setStyle(Paint.Style.FILL);
        dot.setColor(Ui.ACCENT);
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
                state[ix] = (byte) turn(127.5f + nx * 127.5f);
                state[iy] = (byte) turn(127.5f - ny * 127.5f);
            }
            sink.sync();
            invalidate();
            return true;
        }
        if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
            hx = hy = 0;
            synchronized (state) {
                state[ix] = 127;
                state[iy] = 127;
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

    private int turn(float v) {
        return (int) Math.max(0, Math.min(255, v));
    }
}
