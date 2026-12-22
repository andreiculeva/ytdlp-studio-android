package com.ytdlpstudio;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/** What you see while editing sound: how loud the last moments were, left above and right below. */
final class SoundStage extends View {
    private final float[] l = new float[160], r = new float[160];
    private int at;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float d;

    SoundStage(Context c) {
        super(c);
        d = Ui.dp(c, 100) / 100f;
        p.setStrokeCap(Paint.Cap.ROUND);
        setContentDescription("Loudness");
    }

    void push(float left, float right) {
        at = (at + 1) % l.length;
        l[at] = left;
        r[at] = right;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        float W = getWidth(), H = getHeight(), step = 6 * d, mid = H / 2, room = H / 2 - 12 * d;
        p.setStrokeWidth(3 * d);
        int n = Math.min(l.length, (int) (W / step));
        for (int i = 0; i < n; i++) {
            int k = (at - i + l.length * 2) % l.length;
            float x = W - (W - (n - 1) * step) / 2 - i * step, fade = 1 - i / (float) n;
            float a = (float) Math.sqrt(Math.min(1, l[k])) * room, b = (float) Math.sqrt(Math.min(1, r[k])) * room;
            boolean loud = l[k] > .96f || r[k] > .96f;
            p.setColor(Ui.alpha(loud ? Ui.RED : Ui.ACCENT, .25f + .75f * fade));
            if (a + b < d) p.setColor(Ui.LINE);
            c.drawLine(x, mid - Math.max(.5f * d, a), x, mid + Math.max(.5f * d, b), p);
        }
    }
}
