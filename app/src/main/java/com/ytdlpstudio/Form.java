package com.ytdlpstudio;

import android.app.Activity;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

/** Builds rows of options with hairlines between them. Every row writes straight to its setting. */
final class Form {
    private final Activity a;
    private final LinearLayout into;
    private final Runnable changed;

    Form(Activity a, LinearLayout into, Runnable changed) {
        this.a = a;
        this.into = into;
        this.changed = changed;
    }

    private int dp(float v) {
        return Ui.dp(a, v);
    }

    void add(View v) {
        if (into.getChildCount() > 0) into.addView(Ui.line(a), Ui.margins(Ui.lp(Ui.MATCH, Math.max(1, dp(.75f))), a, 16, 0, 16, 0));
        into.addView(v, Ui.lp(Ui.MATCH, Ui.WRAP));
    }

    ValueRow select(String label, String[] labels, String[] values, Supplier<String> get, Consumer<String> set) {
        String[] vals = values == null ? labels : values;
        ValueRow[] r = new ValueRow[1];
        r[0] = new ValueRow(a, 0, label, labels[Math.max(0, MainActivity.indexOf(vals, get.get()))], () ->
                Sheet.choose(a, label, labels, null, Math.max(0, MainActivity.indexOf(vals, get.get())), i -> {
                    set.accept(vals[i]);
                    r[0].set(labels[i]);
                    changed.run();
                }));
        add(r[0]);
        return r[0];
    }

    /** empty is what the row says when nothing is filled in. */
    ValueRow text(String label, String help, String example, String empty, int type, Supplier<String> get, Consumer<String> set) {
        ValueRow[] r = new ValueRow[1];
        r[0] = new ValueRow(a, 0, label, get.get().isEmpty() ? empty : get.get(), () ->
                Sheet.input(a, label, help, example, get.get(), type, "Save", s -> {
                    set.accept(s);
                    r[0].set(get.get().isEmpty() ? empty : get.get());
                    changed.run();
                }));
        add(r[0]);
        return r[0];
    }

    void toggle(String label, String hint, Supplier<Boolean> get, Consumer<Boolean> set) {
        LinearLayout r = Ui.row(a);
        r.setMinimumHeight(dp(50));
        r.setPadding(dp(16), dp(9), dp(14), dp(9));
        r.setBackground(Ui.ripple(a, 0, 12));
        r.addView(two(label, hint), Ui.margins(Ui.lp(0, Ui.WRAP, 1), a, 0, 0, 14, 0));
        Toggle t = new Toggle(a, get.get(), v -> {
            set.accept(v);
            changed.run();
        });
        t.setContentDescription(label);
        r.addView(t);
        r.setOnClickListener(v -> t.toggle());
        add(r);
    }

    private LinearLayout two(String label, String hint) {
        LinearLayout col = Ui.column(a);
        col.addView(Ui.text(a, label, 15, Ui.FG, false));
        if (hint != null) {
            TextView h = Ui.text(a, hint, 13, Ui.MUTED, false);
            h.setPadding(0, dp(3), 0, 0);
            col.addView(h);
        }
        return col;
    }

    void number(String label, String hint, int min, int max, IntSupplier get, IntConsumer set) {
        LinearLayout r = Ui.row(a);
        r.setMinimumHeight(dp(50));
        r.setPadding(dp(16), dp(4), dp(6), dp(4));
        r.addView(two(label, hint), Ui.lp(0, Ui.WRAP, 1));
        ImageView minus = Ui.iconButton(a, R.drawable.ic_minus, "Less"), plus = Ui.iconButton(a, R.drawable.ic_plus, "More");
        TextView v = Ui.text(a, "", 15.5f, Ui.FG, true);
        v.setGravity(Gravity.CENTER);
        v.setMinWidth(dp(34));
        Runnable show = () -> {
            int n = get.getAsInt();
            v.setText(String.valueOf(n));
            minus.setAlpha(n <= min ? .3f : 1);
            plus.setAlpha(n >= max ? .3f : 1);
        };
        View.OnClickListener step = b -> {
            int n = Math.max(min, Math.min(max, get.getAsInt() + (b == plus ? 1 : -1)));
            if (n == get.getAsInt()) return;
            Ui.tick(b);
            set.accept(n);
            show.run();
            changed.run();
        };
        repeat(minus, step);
        repeat(plus, step);
        show.run();
        r.addView(minus);
        r.addView(v);
        r.addView(plus);
        add(r);
    }

    /** Tap for one step, hold to keep going. */
    private static void repeat(View b, View.OnClickListener step) {
        b.setOnClickListener(step);
        b.setOnLongClickListener(v -> {
            v.post(new Runnable() {
                @Override
                public void run() {
                    if (!v.isPressed() || !v.isAttachedToWindow()) return;
                    step.onClick(v);
                    v.postDelayed(this, 70);
                }
            });
            return true;
        });
    }

    /** Label, live value and slider. A reset button appears once the value differs from the default. */
    void slider(String label, double min, double max, double step, String unit, double normal, boolean integer, Supplier<String> get, Consumer<String> set) {
        LinearLayout box = Ui.column(a);
        box.setPadding(dp(16), dp(6), dp(4), dp(4));
        LinearLayout head = Ui.row(a);
        head.setMinimumHeight(dp(32));
        head.addView(Ui.text(a, label, 15, Ui.FG, false), Ui.lp(0, Ui.WRAP, 1));
        TextView val = Ui.text(a, "", 14.5f, Ui.FG, true);
        ImageView reset = Ui.iconButton(a, R.drawable.ic_undo_2, "Reset " + label.toLowerCase(java.util.Locale.ROOT));
        int p = dp(7);
        reset.setPadding(p, p, p, p);
        Ui.setIcon(reset, R.drawable.ic_undo_2, Ui.MUTED);
        head.addView(reset, Ui.margins(Ui.lp(dp(32), dp(32)), a, 0, 0, 4, 0));
        head.addView(val, Ui.margins(Ui.lp(Ui.WRAP, Ui.WRAP), a, 0, 0, 12, 0));
        box.addView(head);
        SeekBar sb = Ui.seek(a);
        sb.setMax((int) Math.round((max - min) / step));
        Consumer<Double> show = v -> {
            val.setText((v > 0 && min < 0 ? "+" : "") + fmt(v, integer) + unit);
            reset.setVisibility(Math.abs(v - normal) < step / 2 ? View.INVISIBLE : View.VISIBLE);
        };
        double cur = EditEngine.num(get.get(), normal);
        sb.setProgress((int) Math.round((Math.max(min, Math.min(max, cur)) - min) / step));
        show.accept(cur);
        sb.setContentDescription(label);
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int n, boolean user) {
                if (!user) return;
                double v = min + n * step;
                if (Math.abs(v - normal) < step / 2) Ui.tick(s);          // a small click as you pass the default
                set.accept(fmt(v, integer));
                show.accept(v);
                changed.run();
            }

            @Override
            public void onStartTrackingTouch(SeekBar s) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar s) {
            }
        });
        reset.setOnClickListener(v -> {
            sb.setProgress((int) Math.round((normal - min) / step), true);
            set.accept(fmt(normal, integer));
            show.accept(normal);
            changed.run();
        });
        box.addView(sb, Ui.margins(Ui.lp(Ui.MATCH, dp(34)), a, -10, 0, 0, 0));
        add(box);
    }

    static String fmt(double v, boolean integer) {
        return integer ? String.valueOf((int) Math.round(v)) : EditEngine.g(Math.round(v * 100) / 100.0);
    }

    TextView[] action(int icon, String label, String sub, Runnable tap) {
        LinearLayout r = Ui.row(a);
        r.setMinimumHeight(dp(52));
        r.setPadding(dp(16), dp(8), dp(16), dp(8));
        r.setBackground(Ui.ripple(a, 0, 12));
        r.addView(Ui.icon(a, icon, Ui.ACCENT, 20), Ui.margins(Ui.lp(dp(20), dp(20)), a, 0, 0, 14, 0));
        LinearLayout col = two(label, sub);
        r.addView(col, Ui.lp(0, Ui.WRAP, 1));
        r.setOnClickListener(v -> tap.run());
        add(r);
        return new TextView[]{(TextView) col.getChildAt(0), sub == null ? null : (TextView) col.getChildAt(1)};
    }

    void note(String s) {
        TextView t = Ui.text(a, s, 13, Ui.MUTED, false);
        t.setLineSpacing(0, 1.3f);
        t.setPadding(dp(16), dp(10), dp(16), dp(14));
        into.addView(t);
    }

    static void ellipsize(TextView t, int lines) {
        t.setMaxLines(lines);
        t.setEllipsize(TextUtils.TruncateAt.END);
    }
}
