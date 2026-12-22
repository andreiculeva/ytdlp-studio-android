package com.ytdlpstudio;

import android.content.Context;
import android.content.res.ColorStateList;
import android.view.Gravity;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

/** A button whose icon and label stay together in the middle, however wide it gets. */
final class Btn extends LinearLayout {
    static final int PRIMARY = 0, TONAL = 1, GHOST = 2, DANGER = 3;
    private final ImageView icon;
    private final TextView label;
    private ProgressBar spin;
    private int style;

    Btn(Context c, String text, int iconRes, int style) {
        super(c);
        setGravity(Gravity.CENTER);
        setMinimumHeight(Ui.dp(c, 46));
        setPadding(Ui.dp(c, 16), Ui.dp(c, 8), Ui.dp(c, 16), Ui.dp(c, 8));
        icon = Ui.icon(c, R.drawable.ic_check, Ui.FG, 20);
        addView(icon);
        label = Ui.text(c, text, 15, Ui.FG, true);
        label.setSingleLine(true);
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        addView(label);
        setStyle(style);
        setIcon(iconRes);
        setClickable(true);
        setFocusable(true);
        Ui.press(this);
    }

    Btn setStyle(int s) {
        style = s;
        setBackground(Ui.ripple(getContext(), s == PRIMARY ? Ui.ACCENT : s == GHOST ? 0 : Ui.RAISED, 12));
        int col = color();
        label.setTextColor(col);
        icon.setImageTintList(ColorStateList.valueOf(col));
        return this;
    }

    private int color() {
        return style == PRIMARY ? Ui.ON_ACCENT : style == DANGER ? Ui.RED : style == GHOST ? Ui.ACCENT : Ui.FG;
    }

    Btn small() {
        setMinimumHeight(Ui.dp(getContext(), 36));
        setPadding(Ui.dp(getContext(), 12), Ui.dp(getContext(), 4), Ui.dp(getContext(), 14), Ui.dp(getContext(), 4));
        label.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14);
        LayoutParams p = (LayoutParams) icon.getLayoutParams();
        p.width = p.height = Ui.dp(getContext(), 17);
        return this;
    }

    Btn setText(String s) {
        label.setText(s);
        label.setVisibility(s.isEmpty() ? GONE : VISIBLE);
        gap();
        return this;
    }

    Btn setIcon(int res) {
        icon.setVisibility(res == 0 ? GONE : VISIBLE);
        if (res != 0) {
            icon.setImageResource(res);
            gap();
        }
        return this;
    }

    private void gap() {
        ((LayoutParams) icon.getLayoutParams()).setMarginEnd(label.getText().length() == 0 ? 0 : Ui.dp(getContext(), 7));
        icon.requestLayout();
    }

    void setBusy(boolean busy) {
        if (busy && spin == null) {
            spin = new ProgressBar(getContext());
            spin.setIndeterminateTintList(ColorStateList.valueOf(color()));
            LayoutParams p = Ui.lp(Ui.dp(getContext(), 18), Ui.dp(getContext(), 18));
            p.setMarginEnd(Ui.dp(getContext(), 8));
            addView(spin, 0, p);
        }
        if (spin != null) spin.setVisibility(busy ? VISIBLE : GONE);
        if (busy) icon.setVisibility(GONE);
        setEnabled(!busy);
    }

    @Override
    public void setEnabled(boolean on) {
        super.setEnabled(on);
        setAlpha(on ? 1f : .5f);
    }

    @Override
    public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo i) {
        super.onInitializeAccessibilityNodeInfo(i);
        i.setClassName("android.widget.Button");
    }

    Btn onClick(Runnable r) {
        setOnClickListener((View v) -> r.run());
        return this;
    }
}
