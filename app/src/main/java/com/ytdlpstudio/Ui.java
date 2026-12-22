package com.ytdlpstudio;

import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.animation.StateListAnimator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

/** Design tokens and the small building blocks every screen shares. */
final class Ui {
    /** Graphite, lightest to darkest use: background, surface, raised control, hairline. */
    static final int BG = 0xFF1A1D21, SURFACE = 0xFF23272D, RAISED = 0xFF2F343C, LINE = 0xFF3A4049;
    static final int FG = 0xFFF3F1EC, MUTED = 0xFFA9AFB8, DIM = 0xFF868D98;
    static final int GREEN = 0xFF7BD3A0, RED = 0xFFFF8A7D, BLUE = 0xFF9CC4FF, BLACK = 0xFF0C0E10;
    static final int ON_ACCENT = 0xFF1A1D21;
    /** Leader-tape yellow by default; the person can change it in Options. */
    static int ACCENT = 0xFFF6C945;
    static final int[] ACCENTS = {0xFFF6C945, 0xFFFF9F7A, 0xFF8FD3B6, 0xFF8EC5FF, 0xFFBFA8FF};
    static final String[] ACCENT_NAMES = {"Yellow", "Coral", "Mint", "Sky", "Violet"};

    static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT, WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
    private static Typeface regular = Typeface.DEFAULT, medium = Typeface.DEFAULT_BOLD, semi = Typeface.DEFAULT_BOLD;

    private Ui() {
    }

    static void init(Context c) {
        try {
            regular = Typeface.createFromAsset(c.getAssets(), "fonts/regular.ttf");
            medium = Typeface.createFromAsset(c.getAssets(), "fonts/medium.ttf");
            semi = Typeface.createFromAsset(c.getAssets(), "fonts/semibold.ttf");
        } catch (RuntimeException ignored) {
            // keep the system typeface
        }
        int i = c.getSharedPreferences("look", Context.MODE_PRIVATE).getInt("accent", 0);
        ACCENT = ACCENTS[i >= 0 && i < ACCENTS.length ? i : 0];
    }

    static void setAccent(Context c, int i) {
        c.getSharedPreferences("look", Context.MODE_PRIVATE).edit().putInt("accent", i).apply();
        ACCENT = ACCENTS[i];
    }

    // ───────────────────────────────────────────── measurements & shapes
    static int dp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics()));
    }

    static int alpha(int color, float a) {
        return (Math.round(a * 255) << 24) | (color & 0xFFFFFF);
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

    static GradientDrawable round(Context c, int color, float r, int stroke, float width) {
        GradientDrawable g = round(c, color, r);
        g.setStroke(dp(c, width), stroke);
        return g;
    }

    /** Tablets and unfolded phones: enough room to show things side by side. */
    static boolean large(Context c) {
        android.content.res.Configuration k = c.getResources().getConfiguration();
        return k.screenWidthDp >= 600 && k.screenHeightDp >= 480;          // a phone on its side is wide, but not tall enough
    }

    static Drawable ripple(Context c, int color, float r) {
        return new RippleDrawable(ColorStateList.valueOf(0x2EFFFFFF), color == 0 ? null : round(c, color, r), round(c, 0xFFFFFFFF, r));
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

    static View line(Context c) {
        View v = new View(c);
        v.setBackgroundColor(LINE);
        v.setLayoutParams(lp(MATCH, Math.max(1, dp(c, 0.75f))));
        return v;
    }

    // ───────────────────────────────────────────── type
    static TextView text(Context c, CharSequence s, float sp, int color, boolean strong) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setTypeface(!strong ? regular : sp >= 16 ? semi : medium);
        t.setIncludeFontPadding(false);
        t.setLineSpacing(0, sp >= 20 ? 1.05f : 1.22f);
        if (sp >= 20) t.setLetterSpacing(-0.015f);
        t.setFontFeatureSettings("tnum");                 // digits keep their width, so timers and speeds don't jitter
        return t;
    }

    static EditText edit(Context c, String hint, boolean multiLine) {
        EditText e = new EditText(c);
        e.setHint(hint);
        e.setHintTextColor(DIM);
        e.setTextColor(FG);
        e.setTypeface(regular);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        e.setBackground(round(c, BG, 12, LINE));
        e.setOnFocusChangeListener((v, f) -> v.setBackground(round(c, BG, 12, f ? ACCENT : LINE)));
        e.setPadding(dp(c, 14), dp(c, 12), dp(c, 14), dp(c, 12));
        e.setHighlightColor(alpha(ACCENT, .35f));
        if (Build.VERSION.SDK_INT >= 29) {
            GradientDrawable cur = round(c, ACCENT, 1);
            cur.setSize(dp(c, 2), 0);
            e.setTextCursorDrawable(cur);
        }
        if (multiLine) {
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_VARIATION_URI);
            e.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
            e.setMaxLines(4);
        } else {
            e.setSingleLine(true);
        }
        return e;
    }

    // ───────────────────────────────────────────── icons & buttons
    static Drawable drawable(Context c, int res, int color) {
        Drawable d = c.getDrawable(res).mutate();
        d.setTint(color);
        return d;
    }

    static ImageView icon(Context c, int res, int color, float size) {
        ImageView v = new ImageView(c);
        v.setImageResource(res);
        v.setImageTintList(ColorStateList.valueOf(color));
        v.setLayoutParams(lp(dp(c, size), dp(c, size)));
        v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return v;
    }

    /** A 46dp touch target with a round ripple. The description is read aloud and shown on long press. */
    static ImageView iconButton(Context c, int res, String what) {
        ImageView v = icon(c, res, FG, 46);
        int p = dp(c, 12);
        v.setPadding(p, p, p, p);
        v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        describe(v, what);
        v.setBackground(ripple(c, 0, 23));
        press(v);
        return v;
    }

    static void describe(View v, String what) {
        v.setContentDescription(what);
        if (Build.VERSION.SDK_INT >= 26) v.setTooltipText(what);
    }

    static void setIcon(ImageView v, int res, int color) {
        v.setImageResource(res);
        v.setImageTintList(ColorStateList.valueOf(color));
    }

    static Btn button(Context c, String s, boolean primary) {
        return new Btn(c, s, 0, primary ? Btn.PRIMARY : Btn.TONAL);
    }

    /** Things you can press give way slightly under the finger. */
    static void press(View v) {
        StateListAnimator s = new StateListAnimator();
        s.addState(new int[]{android.R.attr.state_pressed}, scale(v, .96f, 90));
        s.addState(new int[]{}, scale(v, 1f, 160));
        v.setStateListAnimator(s);
    }

    private static ObjectAnimator scale(View v, float to, int ms) {
        ObjectAnimator a = ObjectAnimator.ofPropertyValuesHolder(v,
                PropertyValuesHolder.ofFloat(View.SCALE_X, to), PropertyValuesHolder.ofFloat(View.SCALE_Y, to));
        a.setDuration(ms);
        return a;
    }

    /** Drags that start at the edge of this view belong to it, not to the phone's Back gesture. */
    static void ownEdges(View v) {
        if (Build.VERSION.SDK_INT >= 29) v.addOnLayoutChangeListener((x, l, t, r, b, ol, ot, or, ob) -> {
            int h = b - t, most = dp(v.getContext(), 200), top = Math.max(0, (h - most) / 2);
            v.setSystemGestureExclusionRects(java.util.Collections.singletonList(new android.graphics.Rect(0, top, r - l, Math.min(h, top + most))));
        });
    }

    static void tick(View v) {
        v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
    }

    static SeekBar seek(Context c) {
        SeekBar s = new SeekBar(c);
        s.setProgressTintList(ColorStateList.valueOf(ACCENT));
        s.setThumbTintList(ColorStateList.valueOf(ACCENT));
        s.setProgressBackgroundTintList(ColorStateList.valueOf(DIM));
        s.setSplitTrack(false);
        return s;
    }

    /** Icon, title and one line of help in the middle of an empty area. */
    static LinearLayout empty(Context c, int icon, String title, String body) {
        LinearLayout l = column(c);
        l.setGravity(Gravity.CENTER);
        l.setPadding(dp(c, 32), dp(c, 32), dp(c, 32), dp(c, 32));
        l.addView(icon(c, icon, DIM, 40));
        TextView t = text(c, title, 17, FG, true);
        t.setGravity(Gravity.CENTER);
        l.addView(t, margins(lp(WRAP, WRAP), c, 0, 16, 0, 6));
        TextView b = text(c, body, 14, MUTED, false);
        b.setGravity(Gravity.CENTER);
        l.addView(b);
        return l;
    }
}
