package com.ytdlpstudio;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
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

/** Start of the editor: a new video, the converter, and saved projects. */
public final class ProjectsActivity extends Activity {
    private LinearLayout list;
    private final Set<String> hidden = new HashSet<>();

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = Ui.column(this);
        root.setBackgroundColor(Ui.BG);
        root.addView(OptionsHost.topBar(this, "Edit"));
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout c = Ui.column(this);
        c.setPadding(dp(20), dp(8), dp(20), dp(32));
        LinearLayout top = Ui.row(this);
        top.addView(start(R.drawable.ic_clapperboard, "New video", "Cut, combine, add text, music and effects", Ui.ACCENT, Ui.ON_ACCENT, () -> startActivity(new Intent(this, StudioActivity.class))), Ui.margins(Ui.lp(0, Ui.MATCH, 1), this, 0, 0, 12, 0));
        top.addView(start(R.drawable.ic_refresh_cw, "Convert files", "To MP3, MP4, GIF and more, many at once", Ui.SURFACE, Ui.FG, () -> startActivity(new Intent(this, EditorActivity.class))), Ui.lp(0, Ui.MATCH, 1));
        c.addView(top, Ui.lp(Ui.MATCH, dp(156)));
        list = Ui.column(this);
        c.addView(list);
        sv.addView(c);
        root.addView(sv, Ui.lp(Ui.MATCH, 0, 1));
        setContentView(root);
    }

    private int dp(float v) {
        return Ui.dp(this, v);
    }

    private View start(int icon, String name, String about, int back, int ink, Runnable r) {
        LinearLayout l = Ui.column(this);
        l.setBackground(Ui.ripple(this, back, 16));
        l.setPadding(dp(16), dp(16), dp(14), dp(14));
        l.addView(Ui.icon(this, icon, ink, 30));
        l.addView(new View(this), Ui.lp(1, 0, 1));
        l.addView(Ui.text(this, name, 17, ink, true));
        TextView t = Ui.text(this, about, 13, ink == Ui.FG ? Ui.MUTED : Ui.alpha(ink, .78f), false);
        t.setPadding(0, dp(4), 0, 0);
        l.addView(t);
        Ui.press(l);
        l.setOnClickListener(v -> r.run());
        return l;
    }

    @Override
    protected void onResume() {
        super.onResume();
        fill();
        list.postDelayed(this::fill, 700);               // the editor may still be writing its last save and cover
    }

    @Override
    protected void onPause() {
        Snack.flush();
        super.onPause();
    }

    private void fill() {
        if (isDestroyed()) return;
        list.removeAllViews();
        List<Project> all = Projects.list(this);
        all.removeIf(p -> hidden.contains(p.id));
        if (all.isEmpty()) return;
        list.addView(Ui.text(this, "Projects", 18, Ui.FG, true), Ui.margins(Ui.lp(Ui.WRAP, Ui.WRAP), this, 0, 28, 0, 12));
        int n = Math.max(2, getResources().getConfiguration().screenWidthDp / 190);
        LinearLayout row = null;
        for (int i = 0; i < all.size() || i % n != 0; i++) {
            if (i % n == 0) {
                row = Ui.row(this);
                row.setGravity(Gravity.TOP);
                list.addView(row, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), this, 0, 0, 0, 16));
            }
            View v = i < all.size() ? tile(all.get(i)) : new View(this);
            row.addView(v, Ui.margins(Ui.lp(0, Ui.WRAP, 1), this, 0, 0, i % n == n - 1 ? 0 : 12, 0));
        }
    }

    private View tile(Project p) {
        LinearLayout c = Ui.column(this);
        FrameLayout f = new FrameLayout(this);
        f.setBackground(Ui.round(this, Ui.SURFACE, 12));
        f.setClipToOutline(true);
        ImageView v = new ImageView(this);
        File cover = Projects.cover(this, p.id);
        Bitmap b = cover.isFile() ? BitmapFactory.decodeFile(cover.getPath()) : null;
        if (b != null) {
            v.setImageBitmap(b);
            v.setScaleType(ImageView.ScaleType.CENTER_CROP);
            f.addView(v, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        } else {
            v.setImageDrawable(Ui.drawable(this, R.drawable.ic_film, Ui.DIM));
            f.addView(v, new FrameLayout.LayoutParams(dp(30), dp(30), Gravity.CENTER));
        }
        TextView len = Ui.text(this, StudioActivity.stamp(p.total()), 12, Ui.FG, true);
        len.setBackground(Ui.round(this, 0xB30C0E10, 6));
        len.setPadding(dp(6), dp(3), dp(6), dp(3));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Ui.WRAP, Ui.WRAP, Gravity.BOTTOM | Gravity.END);
        lp.setMargins(0, 0, dp(7), dp(7));
        f.addView(len, lp);
        c.addView(f, Ui.lp(Ui.MATCH, dp(116)));
        LinearLayout r = Ui.row(this);
        LinearLayout t = Ui.column(this);
        TextView name = Ui.text(this, p.name, 14.5f, Ui.FG, true);
        Form.ellipsize(name, 1);
        t.addView(name);
        TextView when = Ui.text(this, DateFormat.getDateInstance(DateFormat.MEDIUM).format(new Date(p.updated)), 12.5f, Ui.MUTED, false);
        when.setPadding(0, dp(3), 0, 0);
        t.addView(when);
        r.addView(t, Ui.lp(0, Ui.WRAP, 1));
        View more = Ui.iconButton(this, R.drawable.ic_ellipsis_vertical, "Actions for " + p.name);
        more.setOnClickListener(x -> menu(p));
        r.addView(more, Ui.margins(Ui.lp(dp(40), dp(46)), this, 0, 0, -8, 0));
        c.addView(r, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), this, 2, 4, 0, 0));
        Ui.press(f);
        View.OnClickListener open = x -> startActivity(new Intent(this, StudioActivity.class).putExtra(StudioActivity.EXTRA_PROJECT, p.id));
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
        Sheet s = new Sheet(this).title(p.name);
        s.item(R.drawable.ic_pencil, "Rename", null, () -> Sheet.input(this, "Project name", null, "Name", p.name, Sheet.TEXT, "Save", n -> {
            if (n.isEmpty()) return;
            p.name = n;
            save(p);
        }));
        s.item(R.drawable.ic_copy, "Duplicate", null, () -> new Thread(() -> {
            try {
                Projects.duplicate(this, p);
                runOnUiThread(this::fill);
            } catch (java.io.IOException e) {
                runOnUiThread(() -> Snack.show(this, "Couldn't duplicate the project. Is the phone full?"));
            }
        }).start());
        s.item(R.drawable.ic_trash_2, "Delete", "Exported videos stay on your phone", Ui.RED, false, () -> {
            hidden.add(p.id);
            fill();
            Snack.show(this, "Project deleted", "Undo", () -> {
                hidden.remove(p.id);
                fill();
            }, () -> Projects.delete(this, p.id));
        });
        s.show();
    }

    private void save(Project p) {
        try {
            Projects.save(this, p);
        } catch (java.io.IOException e) {
            Snack.show(this, "Couldn't save the name");
        }
        fill();
    }
}
