package com.ytdlpstudio;

import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;

import java.util.List;

/** Under the photo on phones: every layer as a small picture, the top one first. */
final class LayerStrip extends LinearLayout {
    private final StudioActivity s;
    private final LinearLayout row;
    private final HorizontalScrollView scroll;

    LayerStrip(StudioActivity s, Runnable list, Runnable add) {
        super(s);
        this.s = s;
        setGravity(Gravity.CENTER_VERTICAL);
        ImageView all = Ui.iconButton(s, R.drawable.ic_layers, "Layers");
        all.setBackground(Ui.ripple(s, Ui.SURFACE, 12));
        all.setOnClickListener(v -> list.run());
        addView(all, Ui.margins(Ui.lp(Ui.dp(s, 46), Ui.dp(s, 54)), s, 10, 0, 8, 0));
        row = Ui.row(s);
        scroll = new HorizontalScrollView(s);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.addView(row);
        addView(scroll, Ui.lp(0, Ui.WRAP, 1));
        ImageView plus = Ui.iconButton(s, R.drawable.ic_plus, "Add to the photo");
        plus.setBackground(Ui.ripple(s, Ui.ACCENT, 12));
        Ui.setIcon(plus, R.drawable.ic_plus, Ui.ON_ACCENT);
        plus.setOnClickListener(v -> add.run());
        addView(plus, Ui.margins(Ui.lp(Ui.dp(s, 46), Ui.dp(s, 54)), s, 8, 0, 10, 0));
    }

    void fill() {
        List<Project.Layer> l = s.project().layers;
        int n = l.size();
        while (row.getChildCount() > n) row.removeViewAt(row.getChildCount() - 1);
        while (row.getChildCount() < n) {
            FrameLayout f = new FrameLayout(s);
            f.addView(new LayerThumb(s, s.strips()), new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
            Ui.press(f);
            row.addView(f, Ui.margins(Ui.lp(Ui.dp(s, 54), Ui.dp(s, 54)), s, 0, 0, 8, 0));
        }
        for (int i = 0; i < n; i++) {
            Project.Layer x = l.get(n - 1 - i);
            boolean on = x.id.equals(s.selected());
            FrameLayout f = (FrameLayout) row.getChildAt(i);
            ((LayerThumb) f.getChildAt(0)).set(x, on);
            f.setOnClickListener(v -> {
                Ui.tick(v);
                s.onSelect(on ? "" : "layer", on ? "" : x.id);
            });
            if (on) reveal(f);
        }
    }

    private void reveal(View f) {
        scroll.post(() -> {
            if (f.getLeft() < scroll.getScrollX() || f.getRight() > scroll.getScrollX() + scroll.getWidth()) scroll.smoothScrollTo(Math.max(0, f.getLeft() - scroll.getWidth() / 2), 0);
        });
    }
}
