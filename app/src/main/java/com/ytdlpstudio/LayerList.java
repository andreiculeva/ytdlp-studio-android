package com.ytdlpstudio;

import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/** All layers, top one first: hide, lock, and drag the grip to change what lies on what. */
final class LayerList extends LinearLayout {
    private final StudioActivity s;
    private final int row;

    LayerList(StudioActivity s) {
        super(s);
        this.s = s;
        row = Ui.dp(s, 60);
        setOrientation(VERTICAL);
        setPadding(Ui.dp(s, 10), Ui.dp(s, 4), Ui.dp(s, 10), Ui.dp(s, 8));
        fill();
    }

    void fill() {
        removeAllViews();
        List<Project.Layer> l = s.project().layers;
        for (int i = l.size() - 1; i >= 0; i--) addView(line(l.get(i)), new LayoutParams(Ui.MATCH, row));
        if (l.isEmpty()) {
            TextView t = Ui.text(s, "Add a photo, words or a shape and it shows up here.", 14, Ui.MUTED, false);
            t.setPadding(Ui.dp(s, 8), Ui.dp(s, 12), Ui.dp(s, 8), Ui.dp(s, 16));
            addView(t);
        }
    }

    private View line(Project.Layer l) {
        LinearLayout r = Ui.row(s);
        boolean on = l.id.equals(s.selected());
        r.setBackground(Ui.ripple(s, on ? Ui.RAISED : 0, 12));
        r.setPadding(Ui.dp(s, 6), 0, 0, 0);
        LayerThumb t = new LayerThumb(s, s.strips());
        t.set(l, on);
        r.addView(t, Ui.lp(Ui.dp(s, 48), Ui.dp(s, 48)));
        LinearLayout c = Ui.column(s);
        TextView n = Ui.text(s, LayerThumb.name(l), 14.5f, l.hidden ? Ui.DIM : Ui.FG, true);
        Form.ellipsize(n, 1);
        c.addView(n);
        String about = (l.opacity < 1 ? Math.round(l.opacity * 100) + "%" : "") + (l.opacity < 1 && l.blend > 0 ? ", " : "") + (l.blend > 0 ? Compositor.BLENDS[Math.min(l.blend, Compositor.BLENDS.length - 1)] : "");
        if (!about.isEmpty()) {
            TextView q = Ui.text(s, about, 12.5f, Ui.MUTED, false);
            q.setPadding(0, Ui.dp(s, 3), 0, 0);
            c.addView(q);
        }
        r.addView(c, Ui.margins(Ui.lp(0, Ui.WRAP, 1), s, 12, 0, 6, 0));
        ImageView eye = Ui.iconButton(s, l.hidden ? R.drawable.ic_eye_off : R.drawable.ic_eye, l.hidden ? "Show layer" : "Hide layer");
        Ui.setIcon(eye, l.hidden ? R.drawable.ic_eye_off : R.drawable.ic_eye, l.hidden ? Ui.DIM : Ui.FG);
        eye.setOnClickListener(v -> toggle(l.id, true));
        r.addView(eye, Ui.lp(Ui.dp(s, 42), Ui.dp(s, 46)));
        ImageView lock = Ui.iconButton(s, l.locked ? R.drawable.ic_lock : R.drawable.ic_lock_open, l.locked ? "Unlock layer" : "Lock layer");
        Ui.setIcon(lock, l.locked ? R.drawable.ic_lock : R.drawable.ic_lock_open, l.locked ? Ui.ACCENT : Ui.DIM);
        lock.setOnClickListener(v -> toggle(l.id, false));
        r.addView(lock, Ui.lp(Ui.dp(s, 42), Ui.dp(s, 46)));
        ImageView grip = Ui.iconButton(s, R.drawable.ic_grip_vertical, "Move layer");
        Ui.setIcon(grip, R.drawable.ic_grip_vertical, Ui.MUTED);
        grip.setStateListAnimator(null);
        grip.setOnTouchListener(new Drag(r, l.id));
        r.addView(grip, Ui.lp(Ui.dp(s, 42), Ui.dp(s, 46)));
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setOnClickListener(v -> {
            s.onSelect("layer", l.id);
            post(this::fill);
        });
        return r;
    }

    private void toggle(String id, boolean hide) {
        s.quick(() -> {
            for (Project.Layer l : s.project().layers) if (l.id.equals(id)) {
                if (hide) l.hidden = !l.hidden;
                else l.locked = !l.locked;
            }
        });
        fill();
    }

    /** Rows make room while one is dragged; the new order is applied when it's let go. */
    private final class Drag implements OnTouchListener {
        private final View r;
        private final String id;
        private float y0;
        private int from, to;

        Drag(View r, String id) {
            this.r = r;
            this.id = id;
        }

        @Override
        public boolean onTouch(View v, MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    y0 = e.getRawY();
                    from = to = indexOfChild(r);
                    r.setElevation(Ui.dp(s, 8));
                    r.setBackground(Ui.round(s, Ui.RAISED, 12, Ui.ACCENT));
                    r.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                    getParent().requestDisallowInterceptTouchEvent(true);
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    float dy = Math.max(-from * row, Math.min((getChildCount() - 1 - from) * row, e.getRawY() - y0));
                    r.setTranslationY(dy);
                    int n = from + Math.round(dy / row);
                    if (n == to) return true;
                    to = n;
                    Ui.tick(r);
                    for (int i = 0; i < getChildCount(); i++) {
                        View o = getChildAt(i);
                        if (o == r) continue;
                        float shift = i > from && i <= to ? -row : i < from && i >= to ? row : 0;
                        o.animate().translationY(shift).setDuration(130).start();
                    }
                    return true;
                }
                default: {
                    int count = getChildCount();
                    if (to != from) s.quick(() -> {
                        List<Project.Layer> l = s.project().layers;
                        for (int i = 0; i < l.size(); i++) if (l.get(i).id.equals(id)) {
                            Project.Layer x = l.remove(i);
                            l.add(Math.max(0, Math.min(l.size(), count - 1 - to)), x);
                            break;
                        }
                    });
                    fill();
                    v.performClick();
                    return true;
                }
            }
        }
    }
}
