package com.yaa3327.hidpad;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/** 自绘软键盘：字母页 / 符号页，Shift 单击生效（不做锁存），⌫ 长按连续删除 */
public class SoftKeyboardView extends View {

    public interface KeySink {
        void sendKey(int usage, int mods);
    }

    private static final int KIND_CHAR = 0;
    private static final int KIND_BACKSPACE = 1;
    private static final int KIND_ENTER = 2;
    private static final int KIND_SPACE = 3;
    private static final int KIND_SHIFT = 4;
    private static final int KIND_LAYER = 5;
    private static final int KIND_GAP = 6;

    private static final float ROW_H_DP = 54f;

    private static class Key {
        String label;
        int usage;
        int mods;
        float weight;
        int kind;
        final RectF rect = new RectF();

        Key(String label, int usage, int mods, float weight, int kind) {
            this.label = label;
            this.usage = usage;
            this.mods = mods;
            this.weight = weight;
            this.kind = kind;
        }
    }

    private final List<List<Key>> rows = new ArrayList<>();
    private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF tmp = new RectF();

    private KeySink sink;
    private int page = 0;
    private boolean shift = false;
    private Key pressed;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Runnable repeat;

    public SoftKeyboardView(Context c) {
        super(c);
        textPaint.setTypeface(Typeface.DEFAULT);
        textPaint.setTextAlign(Paint.Align.CENTER);
        buildRows();
    }

    public void setSink(KeySink sink) {
        this.sink = sink;
    }

    // ------------------------------------------------------------ 布局数据

    private List<Key> rowChars(String s) {
        List<Key> out = new ArrayList<>();
        for (char c : s.toCharArray()) {
            int[] k = KeyMap.fromChar(c);
            if (k == null) continue;
            out.add(new Key(String.valueOf(c), k[0], k[1], 1f, KIND_CHAR));
        }
        return out;
    }

    private static Key special(String label, int usage, float weight, int kind) {
        return new Key(label, usage, 0, weight, kind);
    }

    private void buildRows() {
        rows.clear();
        List<Key> r;
        if (page == 0) {
            r = rowChars("1234567890");
            r.add(special("⌫", KeyMap.K_BACKSPACE, 1.5f, KIND_BACKSPACE));
            rows.add(r);
            rows.add(rowChars("qwertyuiop"));
            rows.add(rowChars("asdfghjkl"));
            r = new ArrayList<>();
            r.add(special("⇧", 0, 1.3f, KIND_SHIFT));
            r.addAll(rowChars("zxcvbnm,."));
            rows.add(r);
            r = new ArrayList<>();
            r.add(special("123", 0, 1.4f, KIND_LAYER));
            r.add(special("", 0, 0.55f, KIND_GAP));
            r.add(special("空格", KeyMap.K_SPACE, 2.4f, KIND_SPACE));
            r.add(special("", 0, 0.55f, KIND_GAP));
            r.add(special("⏎", KeyMap.K_ENTER, 1.5f, KIND_ENTER));
            rows.add(r);
        } else {
            r = rowChars("!@#$%^&*()");
            r.add(special("⌫", KeyMap.K_BACKSPACE, 1.5f, KIND_BACKSPACE));
            rows.add(r);
            rows.add(rowChars("-_=+[]{}\\|"));
            rows.add(rowChars(";:'\",.<>/?"));
            r = new ArrayList<>();
            r.add(special("ABC", 0, 1.4f, KIND_LAYER));
            r.add(special("", 0, 0.55f, KIND_GAP));
            r.add(special("空格", KeyMap.K_SPACE, 2.4f, KIND_SPACE));
            r.add(special("", 0, 0.55f, KIND_GAP));
            r.add(special("⏎", KeyMap.K_ENTER, 1.5f, KIND_ENTER));
            rows.add(r);
        }
    }

    // ------------------------------------------------------------ 绘制

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int w = MeasureSpec.getSize(wSpec);
        int pad = Ui.dp(getContext(), 3);
        int h = Math.round(Ui.dp(getContext(), ROW_H_DP) * rows.size() + pad * (rows.size() + 1));
        if (MeasureSpec.getMode(hSpec) == MeasureSpec.EXACTLY) h = MeasureSpec.getSize(hSpec);
        setMeasuredDimension(w, h);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float pad = Ui.dp(getContext(), 3);
        int n = rows.size();
        if (n == 0) return;
        float rowH = Math.min((getHeight() - pad * (n + 1)) / n, Ui.dp(getContext(), ROW_H_DP));
        float totalH = rowH * n + pad * (n + 1);
        float y = Math.max(pad, (getHeight() - totalH) / 2f + pad);
        float radius = Ui.dp(getContext(), 9);
        float textSize = Math.min(rowH * 0.42f, Ui.dp(getContext(), 18));
        textPaint.setTextSize(textSize);

        for (List<Key> row : rows) {
            float totalW = 0;
            for (Key k : row) totalW += k.weight;
            float unit = (getWidth() - pad * (row.size() + 1)) / totalW;
            float x = pad;
            for (Key k : row) {
                float kw = unit * k.weight;
                k.rect.set(x, y, x + kw, y + rowH);
                drawKey(canvas, k, radius);
                x += kw + pad;
            }
            y += rowH + pad;
        }
    }

    private void drawKey(Canvas canvas, Key k, float radius) {
        if (k.kind == KIND_GAP) return;
        boolean isPressed = k == pressed;
        int fill;
        int fg = Ui.TEXT;
        switch (k.kind) {
            case KIND_ENTER:
                fill = Ui.ACCENT;
                break;
            case KIND_SHIFT:
                fill = shift ? Ui.ACCENT : Ui.CARD2;
                break;
            case KIND_BACKSPACE:
            case KIND_LAYER:
                fill = Ui.KEY_ALT;
                break;
            default:
                fill = Ui.CARD2;
        }
        if (isPressed) fill = Ui.KEY_DOWN_FILL;
        bgPaint.setColor(fill);
        bgPaint.setStyle(Paint.Style.FILL);
        canvas.drawRoundRect(k.rect, radius, radius, bgPaint);

        String label = k.label;
        if (k.kind == KIND_CHAR && shift) label = label.toUpperCase();
        if (k.kind == KIND_SPACE) textPaint.setColor(Ui.SUB);
        else textPaint.setColor(fg);

        Paint.FontMetrics fm = textPaint.getFontMetrics();
        float baseline = k.rect.centerY() - (fm.ascent + fm.descent) / 2f;
        canvas.drawText(label, k.rect.centerX(), baseline, textPaint);
        textPaint.setColor(Ui.TEXT);
    }

    // ------------------------------------------------------------ 触摸

    private Key keyAt(float x, float y) {
        for (List<Key> row : rows) {
            for (Key k : row) {
                if (k.kind != KIND_GAP && k.rect.contains(x, y)) return k;
            }
        }
        return null;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                pressed = keyAt(e.getX(), e.getY());
                invalidate();
                if (pressed != null && pressed.kind == KIND_BACKSPACE) {
                    cancelRepeat();
                    repeat = new Runnable() {
                        int count = 0;

                        @Override
                        public void run() {
                            if (pressed == null || pressed.kind != KIND_BACKSPACE) return;
                            if (count++ > 4) send(KeyMap.K_BACKSPACE, 0);
                            handler.postDelayed(this, 55);
                        }
                    };
                    handler.postDelayed(repeat, 380);
                }
                return true;

            case MotionEvent.ACTION_MOVE:
                Key under = keyAt(e.getX(), e.getY());
                if (under != pressed) {
                    pressed = under;
                    cancelRepeat();
                    invalidate();
                }
                return true;

            case MotionEvent.ACTION_UP:
                cancelRepeat();
                Key up = keyAt(e.getX(), e.getY());
                if (up != null && up == pressed) perform(up);
                pressed = null;
                invalidate();
                return true;

            case MotionEvent.ACTION_CANCEL:
                cancelRepeat();
                pressed = null;
                invalidate();
                return true;
        }
        return super.onTouchEvent(e);
    }

    private void cancelRepeat() {
        if (repeat != null) {
            handler.removeCallbacks(repeat);
            repeat = null;
        }
    }

    private void send(int usage, int mods) {
        if (sink != null) sink.sendKey(usage, mods);
    }

    private void perform(Key k) {
        switch (k.kind) {
            case KIND_SHIFT:
                shift = !shift;
                invalidate();
                return;
            case KIND_LAYER:
                page = 1 - page;
                buildRows();
                invalidate();
                return;
            case KIND_BACKSPACE:
                send(KeyMap.K_BACKSPACE, 0);
                return;
            case KIND_ENTER:
                send(KeyMap.K_ENTER, 0);
                return;
            case KIND_SPACE:
                send(KeyMap.K_SPACE, 0);
                return;
            default:
                int mods = k.mods;
                if (shift) mods |= KeyMap.MOD_SHIFT;
                send(k.usage, mods);
                if (shift) {
                    shift = false;
                    invalidate();
                }
        }
    }
}
