package com.ytdlpstudio;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;

/** Tiny programmatic UI kit with the app's dark palette. */
final class Ui {
    static final int BG = 0xFF0E1016, PANEL = 0xFF141823, CARD = 0xFF1A1F2C, CARD2 = 0xFF222839, HOVER = 0xFF2A3146,
            BORDER = 0xFF2B3244, ENTRY = 0xFF10141D, FG = 0xFFE8EBF3, MUTED = 0xFF8D96AB, DIM = 0xFF5D6579,
            ACCENT = 0xFF7C5CFF, ACCENT_HI = 0xFF9A80FF, ACCENT_LO = 0xFF5D3FE6,
            GREEN = 0xFF2FD18B, RED = 0xFFFF5D73, AMBER = 0xFFFFB547, BLUE = 0xFF4CC2FF;
    static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT, WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    private Ui() {
    }

    static int dp(Context c, float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics());
    }

    static GradientDrawable round(Context c, int color, float r) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(c, r));
        return g;
    }

    static GradientDrawable round(Context c, int color, float r, int stroke) {
        GradientDrawable g = round(c, color, r);
        g.setStroke(dp(c, 1), stroke);
        return g;
    }

    static Drawable ripple(Context c, int color, float r) {
        return new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), round(c, color, r), round(c, 0xFFFFFFFF, r));
    }

    static LinearLayout.LayoutParams lp(int w, int h) {
        return new LinearLayout.LayoutParams(w, h);
    }

    static LinearLayout.LayoutParams lp(int w, int h, float weight) {
        return new LinearLayout.LayoutParams(w, h, weight);
    }

    static LinearLayout.LayoutParams margins(LinearLayout.LayoutParams p, Context c, int l, int t, int r, int b) {
        p.setMargins(dp(c, l), dp(c, t), dp(c, r), dp(c, b));
        return p;
    }

    static TextView text(Context c, CharSequence s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return t;
    }

    static TextView sectionTitle(Context c, String s) {
        TextView t = text(c, s.toUpperCase(), 11.5f, ACCENT_HI, true);
        t.setLetterSpacing(0.08f);
        t.setPadding(0, 0, 0, dp(c, 8));
        return t;
    }

    static Button button(Context c, String s, boolean primary) {
        Button b = new Button(c);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        b.setTextColor(primary ? 0xFFFFFFFF : FG);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setBackground(ripple(c, primary ? ACCENT : CARD2, 12));
        b.setStateListAnimator(null);
        b.setMinHeight(dp(c, 44));
        b.setMinimumHeight(dp(c, 44));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(dp(c, 14), 0, dp(c, 14), 0);
        return b;
    }

    static Button chip(Context c, String s, boolean selected) {
        Button b = button(c, s, false);
        styleChip(c, b, selected);
        b.setMinHeight(dp(c, 38));
        b.setMinimumHeight(dp(c, 38));
        return b;
    }

    static void styleChip(Context c, Button b, boolean selected) {
        b.setBackground(ripple(c, selected ? ACCENT : CARD2, 19));
        b.setTextColor(selected ? 0xFFFFFFFF : MUTED);
    }

    static LinearLayout card(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackground(round(c, CARD, 18));
        int p = dp(c, 14);
        l.setPadding(p, p, p, p);
        return l;
    }

    static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    static LinearLayout column(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    static EditText edit(Context c, String hint, boolean multiLine) {
        EditText e = new EditText(c);
        e.setHint(hint);
        e.setHintTextColor(DIM);
        e.setTextColor(FG);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        e.setBackground(round(c, ENTRY, 12, BORDER));
        int p = dp(c, 12);
        e.setPadding(p, dp(c, 10), p, dp(c, 10));
        if (multiLine) {
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_VARIATION_URI);
            e.setGravity(Gravity.TOP | Gravity.START);
            e.setMinLines(2);
            e.setMaxLines(5);
        } else {
            e.setSingleLine(true);
        }
        return e;
    }

    static ProgressBar progress(Context c) {
        ProgressBar p = new ProgressBar(c, null, android.R.attr.progressBarStyleHorizontal);
        p.setMax(1000);
        p.setProgressTintList(ColorStateList.valueOf(ACCENT));
        p.setIndeterminateTintList(ColorStateList.valueOf(ACCENT_HI));
        p.setProgressBackgroundTintList(ColorStateList.valueOf(ENTRY));
        return p;
    }

    static void tintSwitch(Switch s) {
        int[][] st = {{android.R.attr.state_checked}, {}};
        s.setThumbTintList(new ColorStateList(st, new int[]{ACCENT_HI, 0xFFB0B6C4}));
        s.setTrackTintList(new ColorStateList(st, new int[]{ACCENT, BORDER}));
        s.setTextColor(FG);
    }

    static ArrayAdapter<String> spinnerAdapter(Context c, String[] labels) {
        return new ArrayAdapter<String>(c, android.R.layout.simple_spinner_item, labels) {
            @Override
            public View getView(int pos, View v, ViewGroup parent) {
                TextView t = (TextView) super.getView(pos, v, parent);
                t.setTextColor(FG);
                t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
                return t;
            }

            @Override
            public View getDropDownView(int pos, View v, ViewGroup parent) {
                TextView t = (TextView) super.getDropDownView(pos, v, parent);
                t.setTextColor(FG);
                t.setBackgroundColor(CARD2);
                int p = dp(c, 14);
                t.setPadding(p, p, p, p);
                return t;
            }
        };
    }

    static Spinner spinner(Context c, String[] labels) {
        Spinner s = new Spinner(c, Spinner.MODE_DROPDOWN);
        s.setAdapter(spinnerAdapter(c, labels));
        s.setBackground(round(c, ENTRY, 12, BORDER));
        s.setPopupBackgroundDrawable(round(c, CARD2, 12));
        s.setPadding(dp(c, 4), 0, dp(c, 4), 0);
        return s;
    }

    static View divider(Context c) {
        View v = new View(c);
        v.setBackgroundColor(BORDER);
        v.setLayoutParams(margins(lp(MATCH, dp(c, 1)), c, 0, 10, 0, 10));
        return v;
    }
}
