package com.ytdlpstudio;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.function.IntConsumer;
import java.util.function.IntUnaryOperator;

/** Rows of things to pick from: words, pictures and colours. */
final class Chips {
    static final int[] COLORS = {0xFFFFFFFF, 0xFF000000, 0xFF9AA0A8, 0xFFF6C945, 0xFFFF9F43, 0xFFFF5A4F, 0xFFFF6FA3, 0xFFC26BFF, 0xFF6C7BFF, 0xFF3DA9FF, 0xFF2ED3C6, 0xFF45C86A, 0xFFB7E34B, 0xFF7A4B2A};

    private Chips() {
    }

    private static HorizontalScrollView scroll(LinearLayout row, int pad) {
        Context c = row.getContext();
        HorizontalScrollView h = new HorizontalScrollView(c);
        h.setHorizontalScrollBarEnabled(false);
        h.setClipToPadding(false);
        h.setPadding(Ui.dp(c, pad), 0, Ui.dp(c, pad), 0);
        h.addView(row);
        return h;
    }

    /** Scrolls the chosen one into sight once laid out. */
    private static void reveal(HorizontalScrollView h, LinearLayout row, int sel) {
        if (sel <= 0) return;
        h.post(() -> {
            View v = row.getChildAt(sel);
            if (v != null) h.scrollTo(Math.max(0, v.getLeft() - h.getWidth() / 2 + v.getWidth() / 2), 0);
        });
    }

    static View words(Context c, String[] names, int selected, Typeface[] faces, IntConsumer pick) {
        LinearLayout row = Ui.row(c);
        TextView[] all = new TextView[names.length];
        IntConsumer paint = s -> {
            for (int i = 0; i < all.length; i++) {
                all[i].setBackground(Ui.ripple(c, i == s ? Ui.ACCENT : Ui.RAISED, 10));
                all[i].setTextColor(i == s ? Ui.ON_ACCENT : Ui.FG);
                all[i].setSelected(i == s);
            }
        };
        for (int i = 0; i < names.length; i++) {
            int n = i;
            TextView t = all[i] = Ui.text(c, names[i], faces == null ? 14 : 16, Ui.FG, true);
            if (faces != null) t.setTypeface(faces[i]);
            t.setSingleLine(true);
            t.setGravity(Gravity.CENTER);
            t.setPadding(Ui.dp(c, 15), 0, Ui.dp(c, 15), 0);
            Ui.press(t);
            t.setOnClickListener(v -> {
                Ui.tick(v);
                paint.accept(n);
                pick.accept(n);
            });
            row.addView(t, Ui.margins(Ui.lp(Ui.WRAP, Ui.dp(c, 40)), c, 0, 0, 8, 0));
        }
        paint.accept(selected);
        HorizontalScrollView h = scroll(row, 16);
        reveal(h, row, selected);
        return h;
    }

    /** Pictures (or icons) with a name underneath. */
    static View pictures(Context c, String[] names, IntUnaryOperator icon, Bitmap[] art, int selected, int w, int hgt, IntConsumer pick) {
        LinearLayout row = Ui.row(c);
        FrameLayout[] boxes = new FrameLayout[names.length];
        TextView[] labels = new TextView[names.length];
        IntConsumer paint = s -> {
            for (int i = 0; i < boxes.length; i++) {
                boxes[i].setForeground(i == s ? Ui.round(c, 0, 10, Ui.ACCENT, 2.5f) : null);
                labels[i].setTextColor(i == s ? Ui.ACCENT : Ui.MUTED);
                if (icon != null && (art == null || art[i] == null)) ((ImageView) boxes[i].getChildAt(0)).setImageTintList(ColorStateList.valueOf(i == s ? Ui.ACCENT : Ui.FG));
                ((View) boxes[i].getParent()).setSelected(i == s);
            }
        };
        for (int i = 0; i < names.length; i++) {
            int n = i;
            LinearLayout cell = Ui.column(c);
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            FrameLayout f = boxes[i] = new FrameLayout(c);
            f.setBackground(Ui.round(c, Ui.RAISED, 10));
            f.setClipToOutline(true);
            ImageView v = new ImageView(c);
            if (art != null && art[i] != null) {
                v.setImageBitmap(art[i]);
                v.setScaleType(ImageView.ScaleType.CENTER_CROP);
                f.addView(v, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
            } else {
                if (icon != null) v.setImageResource(icon.applyAsInt(i));
                f.addView(v, new FrameLayout.LayoutParams(Ui.dp(c, 24), Ui.dp(c, 24), Gravity.CENTER));
            }
            cell.addView(f, Ui.lp(Ui.dp(c, w), Ui.dp(c, hgt)));
            TextView t = labels[i] = Ui.text(c, names[i], 12, Ui.MUTED, true);
            t.setSingleLine(true);
            t.setPadding(0, Ui.dp(c, 6), 0, 0);
            cell.addView(t, Ui.lp(Ui.WRAP, Ui.WRAP));
            Ui.press(cell);
            cell.setContentDescription(names[i]);
            cell.setOnClickListener(x -> {
                Ui.tick(x);
                paint.accept(n);
                pick.accept(n);
            });
            row.addView(cell, Ui.margins(Ui.lp(Ui.WRAP, Ui.WRAP), c, 0, 0, 10, 0));
        }
        paint.accept(selected);
        HorizontalScrollView h = scroll(row, 16);
        reveal(h, row, selected);
        return h;
    }

    /** Colour dots. none = true adds a "no colour" choice, reported as 0. */
    static View colors(Activity a, boolean none, int selected, IntConsumer pick) {
        LinearLayout row = Ui.row(a);
        int n = COLORS.length + (none ? 1 : 0);
        View[] dots = new View[n + 1];
        int[] cur = {selected};
        Runnable paint = () -> {
            boolean known = false;
            for (int i = 0; i < n; i++) {
                int col = none ? i == 0 ? 0 : COLORS[i - 1] : COLORS[i];
                boolean on = col == cur[0];
                known |= on;
                ((Dot) dots[i]).set(col, on, false);
            }
            ((Dot) dots[n]).set(cur[0], !known, true);
        };
        for (int i = 0; i <= n; i++) {
            int k = i;
            Dot v = new Dot(a);
            dots[i] = v;
            v.setContentDescription(i == n ? "Own colour" : none && i == 0 ? "None" : "Colour " + (none ? i : i + 1));
            v.setOnClickListener(x -> {
                Ui.tick(x);
                if (k == n) {
                    picker(a, cur[0] == 0 ? 0xFFF6C945 : cur[0], col -> {
                        cur[0] = col;
                        paint.run();
                        pick.accept(col);
                    });
                    return;
                }
                cur[0] = none ? k == 0 ? 0 : COLORS[k - 1] : COLORS[k];
                paint.run();
                pick.accept(cur[0]);
            });
            row.addView(v, Ui.margins(Ui.lp(Ui.dp(a, 38), Ui.dp(a, 38)), a, 0, 0, 6, 0));
        }
        paint.run();
        return scroll(row, 14);
    }

    private static final class Dot extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int color;
        private boolean on, own;

        Dot(Context c) {
            super(c);
            Ui.press(this);
        }

        void set(int color, boolean on, boolean own) {
            this.color = color;
            this.on = on;
            this.own = own;
            setSelected(on);
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            float m = getWidth() / 2f, d = Ui.dp(getContext(), 1), r = m - (on ? 5 : 3) * d;
            p.setStyle(Paint.Style.FILL);
            if (own && !on) {
                p.setShader(new android.graphics.SweepGradient(m, m, new int[]{0xFFFF5A4F, 0xFFF6C945, 0xFF45C86A, 0xFF3DA9FF, 0xFFC26BFF, 0xFFFF5A4F}, null));
                c.drawCircle(m, m, r, p);
                p.setShader(null);
            } else if (color == 0) {
                p.setColor(Ui.RAISED);
                c.drawCircle(m, m, r, p);
                p.setColor(Ui.MUTED);
                p.setStrokeWidth(2 * d);
                c.drawLine(m - r * .45f, m + r * .45f, m + r * .45f, m - r * .45f, p);
            } else {
                p.setColor(color);
                c.drawCircle(m, m, r, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(d);
                p.setColor(0x40FFFFFF);
                c.drawCircle(m, m, r - d / 2, p);
            }
            if (on) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(2.2f * d);
                p.setColor(Ui.ACCENT);
                c.drawCircle(m, m, m - 1.6f * d, p);
            }
        }
    }

    static void picker(Activity a, int start, IntConsumer done) {
        float[] hsv = new float[3];
        Color.colorToHSV(start, hsv);
        Sheet s = new Sheet(a).title("Own colour");
        View sample = new View(a);
        Runnable show = () -> sample.setBackground(Ui.round(a, Color.HSVToColor(hsv), 12, Ui.LINE));
        show.run();
        LinearLayout box = Ui.column(a);
        box.addView(sample, Ui.margins(Ui.lp(Ui.MATCH, Ui.dp(a, 54)), a, 0, 0, 0, 14));
        String[] n = {"Hue", "Strength", "Brightness"};
        for (int i = 0; i < 3; i++) {
            int k = i;
            box.addView(Ui.text(a, n[i], 14, Ui.MUTED, true));
            SeekBar b = Ui.seek(a);
            b.setMax(1000);
            b.setContentDescription(n[i]);
            b.setProgress(Math.round(hsv[k] / (k == 0 ? 360 : 1) * 1000));
            b.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar x, int v, boolean user) {
                    hsv[k] = v / 1000f * (k == 0 ? 359.9f : 1);
                    show.run();
                }

                @Override
                public void onStartTrackingTouch(SeekBar x) {
                }

                @Override
                public void onStopTrackingTouch(SeekBar x) {
                }
            });
            box.addView(b, Ui.lp(Ui.MATCH, Ui.dp(a, 40)));
        }
        s.add(box);
        s.button("Use this colour", 0, Btn.PRIMARY, () -> done.accept(Color.HSVToColor(hsv)));
        s.show();
    }
}
