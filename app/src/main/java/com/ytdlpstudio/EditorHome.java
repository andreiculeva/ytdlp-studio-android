package com.ytdlpstudio;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.text.DateFormat;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** The Editor tab: something new, the converter, and saved projects. */
final class EditorHome extends ScrollView {
    private final Activity a;
    private final LinearLayout list;
    private final Set<String> hidden = new HashSet<>();

    EditorHome(Activity a) {
        super(a);
        this.a = a;
        setVerticalScrollBarEnabled(false);
        LinearLayout c = Ui.column(a);
        c.setPadding(dp(20), dp(8), dp(20), dp(28));
        View[] all = {
                start(R.drawable.ic_clapperboard, "Edit video", "Cut, join, music, effects", Ui.ACCENT, Ui.ON_ACCENT, () -> studio("video", false)),
                start(R.drawable.ic_image, "Edit photo", "Layers, cut-outs, collage", Ui.SURFACE, Ui.FG, () -> studio("photo", false)),
                start(R.drawable.ic_audio_lines, "Edit sound", "Trim, fade, mix, record", Ui.SURFACE, Ui.FG, () -> studio("audio", false)),
                start(R.drawable.ic_image_play, "Video to GIF", "Loop the best moment", Ui.SURFACE, Ui.FG, () -> studio("video", true)),
                start(R.drawable.ic_sticker, "Make a sticker", "For WhatsApp", Ui.SURFACE, Ui.FG, () -> StickerHome.first(a)),
                start(R.drawable.ic_refresh_cw, "Convert files", "To MP3, MP4 and more", Ui.SURFACE, Ui.FG, () -> a.startActivity(new Intent(a, EditorActivity.class)))};
        int w = getResources().getConfiguration().screenWidthDp, n = w >= 1000 ? 6 : w >= 600 ? 3 : 2;
        LinearLayout row = null;
        for (int i = 0; i < all.length; i++) {
            if (i % n == 0) {
                row = Ui.row(a);
                c.addView(row, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), a, 0, 0, 0, 12));
            }
            boolean last = i % n == n - 1 || i == all.length - 1;
            row.addView(all[i], Ui.margins(Ui.lp(0, Ui.MATCH, 1), a, 0, 0, last ? 0 : 12, 0));
        }
        list = Ui.column(a);
        c.addView(list);
        addView(c);
    }

    private void studio(String kind, boolean gif) {
        a.startActivity(new Intent(a, StudioActivity.class).putExtra(StudioActivity.EXTRA_KIND, kind).putExtra(StudioActivity.EXTRA_GIF, gif));
    }

    private int dp(float v) {
        return Ui.dp(a, v);
    }

    private View start(int icon, String name, String about, int back, int ink, Runnable r) {
        LinearLayout l = Ui.column(a);
        l.setBackground(Ui.ripple(a, back, 16));
        l.setPadding(dp(16), dp(15), dp(12), dp(14));
        l.setMinimumHeight(dp(118));
        l.addView(Ui.icon(a, icon, ink, 28));
        l.addView(Ui.text(a, name, 17, ink, true), Ui.margins(Ui.lp(Ui.WRAP, Ui.WRAP), a, 0, 13, 0, 0));
        TextView t = Ui.text(a, about, 13, ink == Ui.FG ? Ui.MUTED : Ui.alpha(ink, .78f), false);
        t.setPadding(0, dp(4), 0, 0);
        l.addView(t);
        Ui.press(l);
        l.setOnClickListener(v -> r.run());
        return l;
    }

    /** Call whenever the page comes into view. */
    void refresh() {
        fill();
        postDelayed(this::fill, 700);                    // the editor may still be writing its last save and cover
    }

    private void fill() {
        if (a.isDestroyed()) return;
        list.removeAllViews();
        List<Project> all = Projects.list(a);
        all.removeIf(p -> hidden.contains(p.id));
        if (all.isEmpty()) return;
        list.addView(Ui.text(a, "Projects", 18, Ui.FG, true), Ui.margins(Ui.lp(Ui.WRAP, Ui.WRAP), a, 0, 28, 0, 12));
        int n = Math.max(2, getResources().getConfiguration().screenWidthDp / 190);
        LinearLayout row = null;
        for (int i = 0; i < all.size() || i % n != 0; i++) {
            if (i % n == 0) {
                row = Ui.row(a);
                row.setGravity(Gravity.TOP);
                list.addView(row, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), a, 0, 0, 0, 16));
            }
            View v = i < all.size() ? tile(all.get(i)) : new View(a);
            row.addView(v, Ui.margins(Ui.lp(0, Ui.WRAP, 1), a, 0, 0, i % n == n - 1 ? 0 : 12, 0));
        }
    }

    private View tile(Project p) {
        LinearLayout c = Ui.column(a);
        FrameLayout f = new FrameLayout(a);
        f.setBackground(Ui.round(a, Ui.SURFACE, 12));
        f.setClipToOutline(true);
        ImageView v = new ImageView(a);
        File cover = Projects.cover(a, p.id);
        Bitmap b = cover.isFile() ? BitmapFactory.decodeFile(cover.getPath()) : null;
        if (b != null) {
            v.setImageBitmap(b);
            v.setScaleType(ImageView.ScaleType.CENTER_CROP);
            f.addView(v, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        } else {
            v.setImageDrawable(Ui.drawable(a, p.kind.equals("audio") ? R.drawable.ic_audio_lines : p.kind.equals("photo") ? R.drawable.ic_image : R.drawable.ic_film, Ui.DIM));
            f.addView(v, new FrameLayout.LayoutParams(dp(30), dp(30), Gravity.CENTER));
        }
        TextView len = Ui.text(a, p.kind.equals("photo") ? "Photo" : StudioActivity.stamp(p.total()), 12, Ui.FG, true);
        len.setBackground(Ui.round(a, 0xB30C0E10, 6));
        len.setPadding(dp(6), dp(3), dp(6), dp(3));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Ui.WRAP, Ui.WRAP, Gravity.BOTTOM | Gravity.END);
        lp.setMargins(0, 0, dp(7), dp(7));
        f.addView(len, lp);
        c.addView(f, Ui.lp(Ui.MATCH, dp(116)));
        LinearLayout r = Ui.row(a);
        LinearLayout t = Ui.column(a);
        TextView name = Ui.text(a, p.name, 14.5f, Ui.FG, true);
        Form.ellipsize(name, 1);
        t.addView(name);
        TextView when = Ui.text(a, DateFormat.getDateInstance(DateFormat.MEDIUM).format(new Date(p.updated)), 12.5f, Ui.MUTED, false);
        when.setPadding(0, dp(3), 0, 0);
        t.addView(when);
        r.addView(t, Ui.lp(0, Ui.WRAP, 1));
        View more = Ui.iconButton(a, R.drawable.ic_ellipsis_vertical, "Actions for " + p.name);
        more.setOnClickListener(x -> menu(p));
        r.addView(more, Ui.margins(Ui.lp(dp(40), dp(46)), a, 0, 0, -8, 0));
        c.addView(r, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), a, 2, 4, 0, 0));
        Ui.press(f);
        View.OnClickListener open = x -> a.startActivity(new Intent(a, StudioActivity.class).putExtra(StudioActivity.EXTRA_PROJECT, p.id));
        f.setContentDescription("Open " + p.name);
        f.setOnClickListener(open);
        t.setOnClickListener(open);
        f.setOnLongClickListener(x -> {
            menu(p);
            return true;
        });
        return c;
    }

    private void menu(Project p) {
        Sheet s = new Sheet(a).title(p.name);
        s.item(R.drawable.ic_pencil, "Rename", null, () -> Sheet.input(a, "Project name", null, "Name", p.name, Sheet.TEXT, "Save", n -> {
            if (n.isEmpty()) return;
            p.name = n;
            save(p);
        }));
        s.item(R.drawable.ic_copy, "Duplicate", null, () -> new Thread(() -> {
            try {
                Projects.duplicate(a, p);
                a.runOnUiThread(this::fill);
            } catch (java.io.IOException e) {
                a.runOnUiThread(() -> Snack.show(a, "Couldn't duplicate the project. Is the phone full?"));
            }
        }).start());
        s.item(R.drawable.ic_trash_2, "Delete", "Exported files stay on your phone", Ui.RED, false, () -> {
            hidden.add(p.id);
            fill();
            Snack.show(a, "Project deleted", "Undo", () -> {
                hidden.remove(p.id);
                fill();
            }, () -> Projects.delete(a, p.id));
        });
        s.show();
    }

    private void save(Project p) {
        try {
            Projects.save(a, p);
        } catch (java.io.IOException e) {
            Snack.show(a, "Couldn't save the name");
        }
        fill();
    }
}
