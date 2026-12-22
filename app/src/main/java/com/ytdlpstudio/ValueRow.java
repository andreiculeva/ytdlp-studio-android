package com.ytdlpstudio;

import android.content.Context;
import android.text.TextUtils;
import android.view.Gravity;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** One line of a settings list: label on the left, current value on the right, tap to change. */
final class ValueRow extends LinearLayout {
    private final TextView value;

    ValueRow(Context c, int icon, String label, String val, Runnable tap) {
        super(c);
        setGravity(Gravity.CENTER_VERTICAL);
        setMinimumHeight(Ui.dp(c, 50));
        setPadding(Ui.dp(c, 16), Ui.dp(c, 6), Ui.dp(c, 12), Ui.dp(c, 6));
        setBackground(Ui.ripple(c, 0, 12));
        if (icon != 0) {
            ImageView i = Ui.icon(c, icon, Ui.MUTED, 20);
            ((LayoutParams) i.getLayoutParams()).setMarginEnd(Ui.dp(c, 12));
            addView(i);
        }
        TextView l = Ui.text(c, label, 15, Ui.FG, false);
        addView(l, Ui.lp(Ui.WRAP, Ui.WRAP));
        value = Ui.text(c, val, 14.5f, Ui.MUTED, false);
        value.setGravity(Gravity.END);
        value.setSingleLine(true);
        value.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        value.setPadding(Ui.dp(c, 16), 0, Ui.dp(c, 6), 0);
        addView(value, Ui.lp(0, Ui.WRAP, 1));
        addView(Ui.icon(c, R.drawable.ic_chevron_right, Ui.DIM, 18));
        setOnClickListener(v -> tap.run());
    }

    ValueRow set(String s) {
        value.setText(s);
        return this;
    }

    /** Rows in one soft container with hairlines between them. */
    static LinearLayout group(Context c, android.view.View... rows) {
        LinearLayout g = Ui.column(c);
        g.setBackground(Ui.round(c, Ui.SURFACE, 14));
        g.setClipToOutline(true);
        for (int i = 0; i < rows.length; i++) {
            if (i > 0) g.addView(Ui.line(c), Ui.margins(Ui.lp(Ui.MATCH, Math.max(1, Ui.dp(c, .75f))), c, 16, 0, 16, 0));
            g.addView(rows[i], Ui.lp(Ui.MATCH, Ui.WRAP));
        }
        return g;
    }
}
