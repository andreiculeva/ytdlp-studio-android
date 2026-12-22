package com.ytdlpstudio;

import android.content.Context;
import android.content.res.ColorStateList;
import android.view.Gravity;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.function.IntConsumer;

/** Two to four choices side by side; the highlight slides to the one you pick. */
final class Segmented extends FrameLayout {
    private final View thumb;
    private final LinearLayout row;
    private int sel;

    Segmented(Context c, int[] icons, String[] labels, int selected, IntConsumer onPick) {
        super(c);
        setBackground(Ui.round(c, Ui.SURFACE, 12));
        int pad = Ui.dp(c, 3);
        setPadding(pad, pad, pad, pad);
        thumb = new View(c);
        thumb.setBackground(Ui.round(c, Ui.RAISED, 10));
        addView(thumb, new LayoutParams(0, Ui.MATCH));
        row = Ui.row(c);
        for (int i = 0; i < labels.length; i++) {
            int n = i;
            LinearLayout cell = Ui.row(c);
            cell.setGravity(Gravity.CENTER);
            cell.setBackground(Ui.ripple(c, 0, 10));
            if (icons != null) {
                ImageView ic = Ui.icon(c, icons[i], Ui.MUTED, 18);
                ((LinearLayout.LayoutParams) ic.getLayoutParams()).setMarginEnd(Ui.dp(c, 7));
                cell.addView(ic);
            }
            TextView t = Ui.text(c, labels[i], 14, Ui.MUTED, true);
            t.setSingleLine(true);
            cell.addView(t);
            cell.setOnClickListener(v -> {
                if (sel == n) return;
                Ui.tick(v);
                set(n, true);
                onPick.accept(n);
            });
            row.addView(cell, Ui.lp(0, Ui.MATCH, 1));
        }
        addView(row, new LayoutParams(Ui.MATCH, Ui.dp(c, 40)));
        sel = selected;
        paint();
    }

    void set(int i, boolean animate) {
        sel = i;
        paint();
        float x = Math.max(0, i) * thumb.getWidth();
        thumb.setAlpha(i < 0 ? 0 : 1);
        if (animate) thumb.animate().translationX(x).setDuration(220).setInterpolator(new DecelerateInterpolator(1.8f)).start();
        else thumb.setTranslationX(x);
    }

    private void paint() {
        for (int i = 0; i < row.getChildCount(); i++) {
            LinearLayout cell = (LinearLayout) row.getChildAt(i);
            cell.setSelected(i == sel);
            for (int k = 0; k < cell.getChildCount(); k++) {
                View v = cell.getChildAt(k);
                if (v instanceof TextView) ((TextView) v).setTextColor(i == sel ? Ui.FG : Ui.MUTED);
                else ((ImageView) v).setImageTintList(ColorStateList.valueOf(i == sel ? Ui.ACCENT : Ui.MUTED));
            }
        }
    }

    @Override
    protected void onLayout(boolean ch, int l, int t, int r, int b) {
        super.onLayout(ch, l, t, r, b);
        int w = row.getWidth() / Math.max(1, row.getChildCount());
        if (thumb.getWidth() != w) {
            thumb.layout(getPaddingLeft(), getPaddingTop(), getPaddingLeft() + w, getHeight() - getPaddingBottom());
            thumb.setTranslationX(Math.max(0, sel) * w);
            thumb.setAlpha(sel < 0 ? 0 : 1);
        }
    }
}
