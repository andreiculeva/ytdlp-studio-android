package com.ytdlpstudio;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.function.Consumer;

/** On/off switch. */
final class Toggle extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private boolean on;
    private float at;
    private Consumer<Boolean> change;
    private ValueAnimator anim;

    Toggle(Context c, boolean on, Consumer<Boolean> change) {
        super(c);
        this.on = on;
        this.change = change;
        at = on ? 1 : 0;
        setClickable(true);
        setOnClickListener(v -> toggle());
    }

    void toggle() {
        on = !on;
        Ui.tick(this);
        if (anim != null) anim.cancel();
        anim = ValueAnimator.ofFloat(at, on ? 1 : 0).setDuration(160);
        anim.addUpdateListener(a -> {
            at = (float) a.getAnimatedValue();
            invalidate();
        });
        anim.start();
        change.accept(on);
    }

    @Override
    protected void onMeasure(int w, int h) {
        setMeasuredDimension(Ui.dp(getContext(), 48), Ui.dp(getContext(), 30));
    }

    private static int mix(int a, int b, float t) {
        int r = 0;
        for (int s = 0; s < 32; s += 8) r |= Math.round(((a >>> s) & 255) + (((b >>> s) & 255) - ((a >>> s) & 255)) * t) << s;
        return r;
    }

    @Override
    protected void onDraw(Canvas c) {
        float h = getHeight(), r = h / 2, in = Ui.dp(getContext(), 4);
        p.setColor(mix(Ui.LINE, Ui.ACCENT, at));
        c.drawRoundRect(0, 0, getWidth(), h, r, r, p);
        p.setColor(mix(Ui.MUTED, Ui.ON_ACCENT, at));
        float k = (r - in) * (.78f + .22f * at);
        c.drawCircle(r + (getWidth() - 2 * r) * at, r, k, p);
    }

    @Override
    public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo i) {
        super.onInitializeAccessibilityNodeInfo(i);
        i.setClassName("android.widget.Switch");
        i.setCheckable(true);
        i.setChecked(on);
    }
}
