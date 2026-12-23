package com.ytdlpstudio;

import android.app.Activity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ScrollView;

import java.util.function.Consumer;

/** The stickers of a pack. Tap one for its options; hold and drag to change the order. */
final class StickerGrid extends ViewGroup {
    interface Moved {
        void to(int from, int to);
    }

    private final int gap;
    private int cols = 3, cell;
    private final Consumer<String> tap;
    private final Moved moved;
    private final int slop;

    StickerGrid(Activity a, Stickers.Pack p, Consumer<String> tap, Moved moved) {
        super(a);
        this.tap = tap;
        this.moved = moved;
        gap = Ui.dp(a, 10);
        slop = ViewConfiguration.get(a).getScaledTouchSlop();
        int side = Ui.dp(a, 130);
        for (int i = 0; i < p.stickers.size(); i++) {
            Stickers.Sticker s = p.stickers.get(i);
            FrameLayout f = new FrameLayout(a);
            f.setBackground(Ui.ripple(a, Ui.SURFACE, 14));
            StickerView v = new StickerView(a);
            v.show(Stickers.file(a, p, s), side);
            FrameLayout.LayoutParams l = new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH);
            int m = Ui.dp(a, 9);
            l.setMargins(m, m, m, m);
            f.addView(v, l);
            if (!s.sound.isEmpty()) {
                View q = Ui.icon(a, R.drawable.ic_volume_2, Ui.FG, 14);
                int d = Ui.dp(a, 5);
                q.setPadding(d, d, d, d);
                q.setBackground(Ui.round(a, 0xCC0C0E10, 12));
                FrameLayout.LayoutParams z = new FrameLayout.LayoutParams(Ui.dp(a, 24), Ui.dp(a, 24), android.view.Gravity.BOTTOM | android.view.Gravity.END);
                z.setMargins(0, 0, Ui.dp(a, 6), Ui.dp(a, 6));
                f.addView(q, z);
            }
            f.setContentDescription("Sticker " + (i + 1) + (s.text.isEmpty() ? "" : ", " + s.text) + (s.sound.isEmpty() ? "" : ", with sound"));
            f.setOnTouchListener(new Drag(s.id));
            f.setOnClickListener(x -> tap.accept(s.id));
            addView(f);
        }
    }

    @Override
    protected void onMeasure(int w, int h) {
        int width = MeasureSpec.getSize(w);
        cols = Math.max(3, width / Ui.dp(getContext(), 128));
        cell = (width - gap * (cols - 1)) / cols;
        for (int i = 0; i < getChildCount(); i++) getChildAt(i).measure(MeasureSpec.makeMeasureSpec(cell, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(cell, MeasureSpec.EXACTLY));
        int rows = (getChildCount() + cols - 1) / cols;
        setMeasuredDimension(width, Math.max(0, rows * (cell + gap) - gap));
    }

    private float left(int i) {
        return i % cols * (cell + gap);
    }

    private float top(int i) {
        return i / cols * (cell + gap);
    }

    @Override
    protected void onLayout(boolean ch, int l, int t, int r, int b) {
        for (int i = 0; i < getChildCount(); i++) {
            int x = (int) left(i), y = (int) top(i);
            getChildAt(i).layout(x, y, x + cell, y + cell);
        }
    }

    private final class Drag implements OnTouchListener {
        private final String id;
        private float x0, y0, x, y;
        private int from, to, scroll0;
        private boolean held;
        private View v;
        private final Runnable lift = this::lift, roll = this::roll;

        Drag(String id) {
            this.id = id;
        }

        private ScrollView page() {
            for (android.view.ViewParent p = getParent(); p != null; p = p.getParent()) if (p instanceof ScrollView) return (ScrollView) p;
            return null;
        }

        private void lift() {
            held = true;
            from = to = indexOfChild(v);
            ScrollView s = page();
            scroll0 = s == null ? 0 : s.getScrollY();
            getParent().requestDisallowInterceptTouchEvent(true);
            v.setPressed(false);
            v.setElevation(Ui.dp(getContext(), 10));
            v.animate().scaleX(1.1f).scaleY(1.1f).setDuration(120).start();
            v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            v.postDelayed(roll, 16);
        }

        /** Near the edge of the screen the page moves along. */
        private void roll() {
            ScrollView s = page();
            if (!held || s == null) return;
            int[] p = new int[2];
            s.getLocationOnScreen(p);
            int edge = Ui.dp(getContext(), 70), by = y < p[1] + edge ? -Ui.dp(getContext(), 7) : y > p[1] + s.getHeight() - edge ? Ui.dp(getContext(), 7) : 0;
            if (by != 0) {
                s.scrollBy(0, by);
                place();
            }
            v.postDelayed(roll, 16);
        }

        private void place() {
            ScrollView s = page();
            float dx = x - x0, dy = y - y0 + (s == null ? 0 : s.getScrollY() - scroll0);
            v.setTranslationX(dx);
            v.setTranslationY(dy);
            int c = Math.max(0, Math.min(cols - 1, Math.round((left(from) + dx) / (cell + gap)))), r = Math.max(0, Math.round((top(from) + dy) / (cell + gap)));
            int n = Math.max(0, Math.min(getChildCount() - 1, r * cols + c));
            if (n == to) return;
            to = n;
            Ui.tick(v);
            for (int i = 0; i < getChildCount(); i++) {
                View o = getChildAt(i);
                if (o == v) continue;
                int k = i > from && i <= to ? i - 1 : i < from && i >= to ? i + 1 : i;
                o.animate().translationX(left(k) - left(i)).translationY(top(k) - top(i)).setDuration(150).start();
            }
        }

        @Override
        public boolean onTouch(View w, MotionEvent e) {
            v = w;
            x = e.getRawX();
            y = e.getRawY();
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    x0 = x;
                    y0 = y;
                    held = false;
                    v.setPressed(true);
                    v.postDelayed(lift, ViewConfiguration.getLongPressTimeout());
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (held) place();
                    else if (Math.hypot(x - x0, y - y0) > slop) {
                        v.removeCallbacks(lift);
                        v.setPressed(false);
                    }
                    return true;
                default:
                    boolean tapped = !held && v.isPressed() && e.getActionMasked() == MotionEvent.ACTION_UP;
                    v.removeCallbacks(lift);
                    v.removeCallbacks(roll);
                    v.setPressed(false);
                    if (held) {
                        held = false;
                        if (e.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                            to = from;
                            for (int i = 0; i < getChildCount(); i++) if (getChildAt(i) != v) getChildAt(i).animate().translationX(0).translationY(0).setDuration(120).start();
                        }
                        int a = from, b = to;
                        v.animate().scaleX(1).scaleY(1).translationX(left(b) - left(a)).translationY(top(b) - top(a)).setDuration(140).withEndAction(() -> {
                            v.setElevation(0);
                            if (a != b) moved.to(a, b);
                        }).start();
                    } else if (tapped) v.performClick();
                    return true;
            }
        }
    }
}
