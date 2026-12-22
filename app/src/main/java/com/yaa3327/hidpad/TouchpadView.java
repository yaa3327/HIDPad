package com.yaa3327.hidpad;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

/** 触控板：单指移动光标、轻点左键、双击双击、长按右键、双指滚动 */
public class TouchpadView extends View {

    public interface Listener {
        void onMove(float dx, float dy);

        void onLeftClick();

        void onDoubleClick();

        void onRightClick();

        void onScroll(int notches);
    }

    private Listener listener;
    private float sensitivity = 1.0f;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF bgRect = new RectF();
    private final RectF pressRect = new RectF();

    private final int slop;
    private final float scrollStep;

    private float lastX, lastY, downX, downY;
    private long downTime;
    private boolean moved;
    private boolean longFired;
    private boolean scrolling;
    private float scrollAcc;
    private float scrollLastY;
    private long lastTapTime;
    private boolean showPress;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable longPress = () -> {
        longFired = true;
        showPress = false;
        invalidate();
        performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
        if (listener != null) listener.onRightClick();
    };

    public TouchpadView(Context c) {
        super(c);
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
        scrollStep = Ui.dp(c, 22);
        setBackground(Ui.round(Ui.CARD, 16, c));
        setClickable(true);
    }

    public void setListener(Listener l) {
        listener = l;
    }

    public void setSensitivity(float s) {
        sensitivity = s;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth(), h = getHeight();
        bgRect.set(0, 0, w, h);

        // 内层淡色指示
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Ui.dp(getContext(), 1));
        paint.setColor(Ui.INNER);
        RectF inner = new RectF(Ui.dp(getContext(), 10), Ui.dp(getContext(), 10),
                w - Ui.dp(getContext(), 10), h - Ui.dp(getContext(), 10));
        canvas.drawRoundRect(inner, Ui.dp(getContext(), 12), Ui.dp(getContext(), 12), paint);

        if (showPress) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Ui.PRESS);
            canvas.drawCircle(pressRect.centerX(), pressRect.centerY(), Ui.dp(getContext(), 26), paint);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = lastX = e.getX();
                downY = lastY = e.getY();
                pressRect.set(lastX - 1, lastY - 1, lastX + 1, lastY + 1);
                downTime = System.currentTimeMillis();
                moved = false;
                longFired = false;
                scrolling = false;
                scrollAcc = 0;
                showPress = true;
                handler.postDelayed(longPress, 460);
                invalidate();
                return true;

            case MotionEvent.ACTION_POINTER_DOWN:
                handler.removeCallbacks(longPress);
                if (e.getPointerCount() >= 2) {
                    scrolling = true;
                    scrollLastY = (e.getY(0) + e.getY(1)) / 2f;
                    scrollAcc = 0;
                    showPress = false;
                    invalidate();
                }
                return true;

            case MotionEvent.ACTION_MOVE:
                if (scrolling && e.getPointerCount() >= 2) {
                    float cy = (e.getY(0) + e.getY(1)) / 2f;
                    scrollAcc += scrollLastY - cy;
                    scrollLastY = cy;
                    int notches = 0;
                    while (scrollAcc >= scrollStep) {
                        notches++;
                        scrollAcc -= scrollStep;
                    }
                    while (scrollAcc <= -scrollStep) {
                        notches--;
                        scrollAcc += scrollStep;
                    }
                    if (notches != 0 && listener != null) listener.onScroll(notches);
                    return true;
                }
                float dx = e.getX() - lastX;
                float dy = e.getY() - lastY;
                lastX = e.getX();
                lastY = e.getY();
                if (Math.abs(e.getX() - downX) > slop || Math.abs(e.getY() - downY) > slop) {
                    moved = true;
                    if (showPress) {
                        showPress = false;
                        invalidate();
                    }
                    if (!longFired) handler.removeCallbacks(longPress);
                }
                if (listener != null) {
                    float k = sensitivity * 1.6f;
                    android.util.Log.d("HidPad", "MOVE " + e.getEventTime() + " "
                            + (int) dx + " " + (int) dy + " hist=" + e.getHistorySize());
                    listener.onMove(dx * k, dy * k);
                }
                return true;

            case MotionEvent.ACTION_POINTER_UP:
                scrolling = false;
                int remain = e.getActionIndex() == 0 ? 1 : 0;
                lastX = e.getX(remain);
                lastY = e.getY(remain);
                return true;

            case MotionEvent.ACTION_UP:
                handler.removeCallbacks(longPress);
                showPress = false;
                invalidate();
                if (!moved && !longFired && !scrolling
                        && System.currentTimeMillis() - downTime < 320) {
                    long now = System.currentTimeMillis();
                    if (now - lastTapTime < 300 && listener != null) {
                        listener.onDoubleClick();
                        lastTapTime = 0;
                    } else {
                        lastTapTime = now;
                        if (listener != null) listener.onLeftClick();
                    }
                    performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
                }
                return true;

            case MotionEvent.ACTION_CANCEL:
                handler.removeCallbacks(longPress);
                showPress = false;
                scrolling = false;
                invalidate();
                return true;
        }
        return super.onTouchEvent(e);
    }
}
