package com.ytdlpstudio;

import android.app.Activity;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/** A short message at the bottom of the screen, optionally with one action such as Undo. */
final class Snack {
    private static View current;
    private static Runnable pending;

    private Snack() {
    }

    static void show(Activity a, String text) {
        show(a, text, null, null, null);
    }

    /** onGone runs when the message leaves without its action being tapped. */
    static void show(Activity a, String text, String action, Runnable onAction, Runnable onGone) {
        if (a.isFinishing() || a.isDestroyed()) {
            Toast.makeText(a.getApplicationContext(), text, Toast.LENGTH_LONG).show();
            if (onGone != null) onGone.run();
            return;
        }
        flush();
        FrameLayout host = a.findViewById(android.R.id.content);
        LinearLayout v = Ui.row(a);
        v.setBackground(Ui.round(a, Ui.FG, 12));
        v.setElevation(Ui.dp(a, 6));
        v.setMinimumHeight(Ui.dp(a, 50));
        v.setPadding(Ui.dp(a, 18), Ui.dp(a, 6), Ui.dp(a, 8), Ui.dp(a, 6));
        TextView t = Ui.text(a, text, 14.5f, Ui.BG, true);
        t.setMaxLines(3);
        v.addView(t, Ui.margins(Ui.lp(0, Ui.WRAP, 1), a, 0, 6, 10, 6));
        View[] self = {v};
        pending = onGone;
        if (action != null) {
            TextView b = Ui.text(a, action, 14.5f, Ui.BG, true);
            b.setPaintFlags(b.getPaintFlags() | android.graphics.Paint.UNDERLINE_TEXT_FLAG);
            b.setPadding(Ui.dp(a, 12), Ui.dp(a, 10), Ui.dp(a, 12), Ui.dp(a, 10));
            b.setOnClickListener(x -> {
                pending = null;
                hide(self[0]);
                onAction.run();
            });
            v.addView(b);
        }
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(Ui.MATCH, Ui.WRAP, Gravity.BOTTOM);
        int m = Ui.dp(a, 14);
        p.setMargins(m, m, m, m + (a instanceof EditorActivity || a instanceof MainActivity ? Ui.dp(a, 66) : a instanceof StudioActivity ? Ui.dp(a, 70) : 0));
        host.addView(v, p);
        current = v;
        v.setTranslationY(Ui.dp(a, 90));
        v.setAlpha(0);
        v.animate().translationY(0).alpha(1).setDuration(240).setInterpolator(new DecelerateInterpolator(2)).start();
        v.announceForAccessibility(text);
        v.postDelayed(() -> {
            if (current == self[0]) flush();
        }, action == null ? 3200 : 5000);
    }

    /** Ends the current message now, running what was waiting on it. */
    static void flush() {
        View v = current;
        Runnable r = pending;
        current = null;
        pending = null;
        if (v != null) hide(v);
        if (r != null) r.run();
    }

    private static void hide(View v) {
        if (current == v) current = null;
        v.animate().alpha(0).translationY(v.getHeight() / 2f).setDuration(150).withEndAction(() -> {
            if (v.getParent() != null) ((ViewGroup) v.getParent()).removeView(v);
        }).start();
    }
}
