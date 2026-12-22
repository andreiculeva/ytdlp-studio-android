package com.ytdlpstudio;

import android.app.Activity;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.WindowManager;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.function.Consumer;
import java.util.function.IntConsumer;

/** A panel that rises from the bottom. Drag it down, tap outside or press back to close. */
final class Sheet {
    final Activity a;
    /** Scrolling content. */
    final LinearLayout body;
    private final Dialog dlg;
    private final FrameLayout root;
    private final LinearLayout panel, head, foot;
    private final ColorDrawable scrim = new ColorDrawable(0xB30C0E10);
    private final ScrollView scroll;
    private Runnable onCancel;
    private boolean closing;
    /** Large screens show a card in the middle instead of a panel at the bottom. */
    private final boolean card;

    Sheet(Activity a) {
        this.a = a;
        card = Ui.large(a);
        dlg = new Dialog(a, R.style.Studio_Sheet) {
            @Override
            public void onBackPressed() {
                close();
            }
        };
        root = new FrameLayout(a);
        root.setBackground(scrim);
        root.setOnClickListener(v -> close());
        panel = new LinearLayout(a) {
            @Override
            protected void onMeasure(int w, int h) {
                int max = (int) (MeasureSpec.getSize(h) * (card ? .8f : .9f));
                super.onMeasure(w, MeasureSpec.makeMeasureSpec(max, MeasureSpec.AT_MOST));
            }
        };
        panel.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Ui.SURFACE);
        float r = dp(22);
        bg.setCornerRadii(card ? new float[]{r, r, r, r, r, r, r, r} : new float[]{r, r, r, r, 0, 0, 0, 0});
        panel.setBackground(bg);
        panel.setClickable(true);

        head = Ui.column(a);
        View grip = new View(a);
        grip.setBackground(Ui.round(a, Ui.LINE, 2));
        LinearLayout.LayoutParams gp = Ui.lp(dp(36), dp(4));
        gp.gravity = Gravity.CENTER_HORIZONTAL;
        gp.setMargins(0, dp(10), 0, dp(12));
        head.addView(grip, gp);
        head.setOnTouchListener(new Drag());
        panel.addView(head);
        scroll = new ScrollView(a);
        scroll.setVerticalScrollBarEnabled(false);
        body = Ui.column(a);
        body.setPadding(0, 0, 0, dp(12));
        scroll.addView(body);
        panel.addView(scroll, Ui.lp(Ui.MATCH, Ui.WRAP, 1));
        foot = Ui.column(a);
        foot.setPadding(dp(20), 0, dp(20), dp(14));
        foot.setVisibility(View.GONE);
        panel.addView(foot);
        FrameLayout.LayoutParams pp = new FrameLayout.LayoutParams(Math.min(a.getResources().getDisplayMetrics().widthPixels, dp(560)), Ui.WRAP, card ? Gravity.CENTER : Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        root.addView(panel, pp);
        root.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        root.setOnApplyWindowInsetsListener((v, in) -> {
            if (card) root.setPadding(0, in.getSystemWindowInsetTop(), 0, in.getSystemWindowInsetBottom());
            else panel.setPadding(0, 0, 0, in.getSystemWindowInsetBottom());     // gesture bar, or the keyboard when it's up
            return in;
        });
        dlg.setContentView(root);
    }

    private int dp(float v) {
        return Ui.dp(a, v);
    }

    // ───────────────────────────────────────────── content
    Sheet title(CharSequence s) {
        TextView t = Ui.text(a, s, 20, Ui.FG, true);
        t.setMaxLines(3);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        head.addView(t, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), a, 20, 2, 20, 10));
        return this;
    }

    Sheet header(View v) {
        head.addView(v, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), a, 20, 2, 20, 16));
        return this;
    }

    Sheet message(CharSequence s) {
        TextView t = Ui.text(a, s, 15, Ui.MUTED, false);
        t.setLineSpacing(0, 1.35f);
        body.addView(t, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), a, 20, 0, 20, 14));
        return this;
    }

    Sheet add(View v) {
        body.addView(v, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), a, 20, 0, 20, 12));
        return this;
    }

    Sheet divider() {
        View l = Ui.line(a);
        body.addView(l, Ui.margins(Ui.lp(Ui.MATCH, Math.max(1, dp(.75f))), a, 20, 6, 20, 6));
        return this;
    }

    /** A tappable row. Closes the sheet, then runs. */
    Sheet item(int icon, String label, String sub, Runnable r) {
        return item(icon, label, sub, Ui.FG, false, r);
    }

    Sheet item(int icon, String label, String sub, int color, boolean selected, Runnable r) {
        LinearLayout row = Ui.row(a);
        row.setBackground(Ui.ripple(a, 0, 0));
        row.setMinimumHeight(dp(sub == null ? 52 : 60));
        row.setPadding(dp(20), dp(8), dp(20), dp(8));
        if (icon != 0) {
            View ic = Ui.icon(a, icon, color == Ui.FG ? Ui.MUTED : color, 22);
            ((LinearLayout.LayoutParams) ic.getLayoutParams()).setMarginEnd(dp(16));
            row.addView(ic);
        }
        LinearLayout col = Ui.column(a);
        TextView t = Ui.text(a, label, 15.5f, color, selected);
        col.addView(t);
        if (sub != null) {
            TextView s = Ui.text(a, sub, 13, Ui.MUTED, false);
            s.setPadding(0, dp(3), 0, 0);
            col.addView(s);
        }
        row.addView(col, Ui.lp(0, Ui.WRAP, 1));
        if (selected) row.addView(Ui.icon(a, R.drawable.ic_check, Ui.ACCENT, 20));
        row.setOnClickListener(v -> close(r));
        body.addView(row);
        return this;
    }

    /** Small heading between groups of rows. */
    Sheet heading(String s) {
        body.addView(Ui.text(a, s, 14, Ui.MUTED, true), Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), a, 20, 16, 20, 6));
        return this;
    }

    /** Full-width button that stays visible under the scrolling part. */
    Btn button(String text, int icon, int style, Runnable r) {
        Btn b = new Btn(a, text, icon, style);
        b.setOnClickListener(v -> close(r));
        foot.setVisibility(View.VISIBLE);
        foot.addView(b, Ui.margins(Ui.lp(Ui.MATCH, dp(50)), a, 0, 8, 0, 0));
        return b;
    }

    /** Replaces the scrolling part with a view that scrolls by itself (long lists). */
    Sheet fill(View v) {
        panel.removeView(scroll);
        panel.addView(v, 1, Ui.lp(Ui.MATCH, Ui.WRAP, 1));
        return this;
    }

    /** Runs when the sheet goes away without anything being chosen. */
    Sheet onCancel(Runnable r) {
        onCancel = r;
        return this;
    }

    // ───────────────────────────────────────────── showing
    Sheet show() {
        if (a.isFinishing() || a.isDestroyed()) return this;
        dlg.show();
        dlg.getWindow().setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
        dlg.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        dlg.getWindow().setNavigationBarColor(0);
        scrim.setAlpha(0);
        panel.setVisibility(View.INVISIBLE);
        panel.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                panel.getViewTreeObserver().removeOnPreDrawListener(this);
                panel.setVisibility(View.VISIBLE);
                if (card) {
                    panel.setAlpha(0);
                    panel.setScaleX(.94f);
                    panel.setScaleY(.94f);
                    panel.animate().alpha(1).scaleX(1).scaleY(1).setDuration(200).setInterpolator(new DecelerateInterpolator(2f)).setUpdateListener(x -> scrim.setAlpha((int) (0xB3 * panel.getAlpha()))).start();
                    return true;
                }
                panel.setTranslationY(panel.getHeight());
                panel.animate().translationY(0).setDuration(300).setInterpolator(new DecelerateInterpolator(2.2f))
                        .setUpdateListener(x -> dim()).start();
                return true;
            }
        });
        return this;
    }

    private void dim() {
        float h = Math.max(1, panel.getHeight());
        scrim.setAlpha((int) (0xB3 * Math.max(0, 1 - panel.getTranslationY() / h)));
    }

    boolean isShowing() {
        return dlg.isShowing() && !closing;
    }

    void close() {
        close(null);
    }

    void close(Runnable then) {
        if (closing) return;
        closing = true;
        if (card) panel.animate().alpha(0);
        panel.animate().translationY(card ? panel.getTranslationY() : panel.getHeight()).setDuration(card ? 130 : 180).setInterpolator(new AccelerateInterpolator())
                .setUpdateListener(x -> {
                    if (card) scrim.setAlpha((int) (0xB3 * panel.getAlpha()));
                    else dim();
                }).withEndAction(() -> {
                    try {
                        dlg.dismiss();
                    } catch (IllegalArgumentException ignored) {
                        // its screen is already gone
                    }
                    if (then != null) then.run();
                    else if (onCancel != null) onCancel.run();
                }).start();
    }

    private final class Drag implements View.OnTouchListener {
        private float y0;
        private VelocityTracker vt;

        @Override
        public boolean onTouch(View v, MotionEvent e) {
            float y = e.getRawY();
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    y0 = y;
                    vt = VelocityTracker.obtain();
                    return true;
                case MotionEvent.ACTION_MOVE:
                    MotionEvent raw = MotionEvent.obtain(e);
                    raw.setLocation(e.getRawX(), y);
                    vt.addMovement(raw);
                    raw.recycle();
                    panel.setTranslationY(Math.max(0, y - y0));
                    dim();
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    vt.computeCurrentVelocity(1000);
                    boolean out = panel.getTranslationY() > panel.getHeight() * .35f || vt.getYVelocity() > dp(700);
                    vt.recycle();
                    if (out && e.getActionMasked() == MotionEvent.ACTION_UP) close();
                    else panel.animate().translationY(0).setDuration(200).setUpdateListener(x -> dim()).start();
                    return true;
                default:
                    return false;
            }
        }
    }

    // ───────────────────────────────────────────── ready-made sheets
    static void choose(Activity a, String title, String[] labels, String[] subs, int selected, IntConsumer pick) {
        Sheet s = new Sheet(a).title(title);
        for (int i = 0; i < labels.length; i++) {
            int n = i;
            s.item(0, labels[i], subs == null ? null : subs[i], Ui.FG, i == selected, () -> pick.accept(n));
        }
        s.show();
    }

    static void confirm(Activity a, String title, String body, String action, Runnable r) {
        Sheet s = new Sheet(a).title(title).message(body);
        s.button(action, 0, Btn.DANGER, r);
        s.button("Cancel", 0, Btn.GHOST, null);
        s.show();
    }

    static void input(Activity a, String title, String help, String hint, String value, int type, String action, Consumer<String> done) {
        Sheet s = new Sheet(a).title(title);
        if (help != null) s.message(help);
        EditText e = Ui.edit(a, hint, false);
        e.setInputType(type);
        e.setText(value);
        e.setSelection(e.getText().length());
        s.add(e);
        Runnable ok = () -> s.close(() -> done.accept(e.getText().toString().trim()));
        s.button(action, 0, Btn.PRIMARY, null).setOnClickListener(v -> ok.run());
        e.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        e.setOnEditorActionListener((v, id, ev) -> {
            ok.run();
            return true;
        });
        s.show();
        s.keyboard(e);
    }

    void keyboard(EditText e) {
        e.requestFocus();
        dlg.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
    }

    static final int TEXT = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES;
    static final int CODE = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS;

    static void log(Activity a, String title, String text) {
        Sheet s = new Sheet(a).title(title);
        TextView t = code(a, text);
        s.add(t);
        s.button("Copy", R.drawable.ic_copy, Btn.TONAL, () -> copy(a, text));
        s.show();
    }

    static TextView code(Context c, String text) {
        TextView t = Ui.text(c, text, 12, Ui.MUTED, false);
        t.setTypeface(Typeface.MONOSPACE);
        t.setTextIsSelectable(true);
        t.setBackground(Ui.round(c, Ui.BG, 12));
        int p = Ui.dp(c, 14);
        t.setPadding(p, p, p, p);
        return t;
    }

    static void copy(Activity a, String s) {
        ClipboardManager cm = a.getSystemService(ClipboardManager.class);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("text", s));
        Snack.show(a, "Copied");
    }
}
