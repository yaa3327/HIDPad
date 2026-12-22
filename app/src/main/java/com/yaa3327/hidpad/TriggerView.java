package com.yaa3327.hidpad;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/** 扳机条：按位置决定开度，横向或竖直填充，文字带百分比 */
class TriggerView extends View {
    private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint txtPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();
    private final String label;
    private final boolean fromLeft;
    private final boolean vertical;
    private int val;

    TriggerView(Context c, String label, boolean fromLeft, boolean vertical) {
        super(c);
        this.label = label;
        this.fromLeft = fromLeft;
        this.vertical = vertical;
        bgPaint.setColor(Ui.CARD);
        fillPaint.setColor((Ui.ACCENT & 0x00FFFFFF) | 0xB0000000);
        txtPaint.setColor(Ui.TEXT);
        txtPaint.setTextAlign(Paint.Align.CENTER);
        txtPaint.setTextSize(Ui.dp(c, vertical ? 11 : 13));
        txtPaint.setFakeBoldText(true);
    }

    void setVal(int v) {
        if (val != v) {
            val = v;
            invalidate();
        }
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        float r = Math.min(w, h) / 2f;
        box.set(0, 0, w, h);
        c.drawRoundRect(box, r, r, bgPaint);
        if (val > 0) {
            int save = c.save();
            if (vertical) {
                c.clipRect(0, h * (1f - val / 255f), w, h);   // 从底部往上填充
            } else {
                float fw = w * val / 255f;
                c.clipRect(fromLeft ? 0 : w - fw, 0, fromLeft ? fw : w, h);
            }
            c.drawRoundRect(box, r, r, fillPaint);
            c.restoreToCount(save);
        }
        int pct = Math.round(val * 100f / 255f);
        String s = pct > 0 ? label + " " + pct : label;
        Paint.FontMetrics fm = txtPaint.getFontMetrics();
        c.drawText(s, w / 2f, h / 2f - (fm.ascent + fm.descent) / 2f, txtPaint);
    }
}
