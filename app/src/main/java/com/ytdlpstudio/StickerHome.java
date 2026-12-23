package com.ytdlpstudio;

import android.app.Activity;
import android.content.Intent;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;

/** The Stickers tab: every pack, and the way to a new sticker. */
final class StickerHome extends ScrollView {
    static final int REQ_IMPORT = 71;
    private final Activity a;
    private final LinearLayout page;

    StickerHome(Activity a) {
        super(a);
        this.a = a;
        setVerticalScrollBarEnabled(false);
        page = Ui.column(a);
        page.setPadding(dp(20), dp(8), dp(20), dp(28));
        addView(page);
    }

    private int dp(float v) {
        return Ui.dp(a, v);
    }

    void refresh() {
        page.removeAllViews();
        List<Stickers.Pack> l = Stickers.list(a);
        if (l.isEmpty()) {
            LinearLayout e = Ui.empty(a, R.drawable.ic_sticker, "Make your own stickers", "From photos, videos, GIFs or words, with sound if you like. Add them to WhatsApp as a pack.");
            Btn b = new Btn(a, "Make a sticker", R.drawable.ic_plus, Btn.PRIMARY);
            b.setOnClickListener(v -> first(a));
            e.addView(b, Ui.margins(Ui.lp(Ui.WRAP, dp(50)), a, 0, 22, 0, 0));
            Btn i = new Btn(a, "Open a pack file", R.drawable.ic_folder_open, Btn.GHOST);
            i.setOnClickListener(v -> bring());
            e.addView(i, Ui.margins(Ui.lp(Ui.WRAP, dp(46)), a, 0, 8, 0, 0));
            page.addView(e, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), a, 0, 70, 0, 0));
            return;
        }
        LinearLayout r = Ui.row(a);
        Btn b = new Btn(a, "New sticker", R.drawable.ic_plus, Btn.PRIMARY);
        b.setOnClickListener(v -> first(a));
        r.addView(b, Ui.margins(Ui.lp(0, dp(50), 1), a, 0, 0, 10, 0));
        Btn n = new Btn(a, "New pack", R.drawable.ic_folder_plus, Btn.TONAL);
        n.setOnClickListener(v -> StickerSheet.newPack(a, this::open));
        r.addView(n, Ui.lp(0, dp(50), 1));
        page.addView(r, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), a, 0, 0, 0, 18));
        boolean wide = getResources().getConfiguration().screenWidthDp >= 840;
        LinearLayout row = null;
        for (int i = 0; i < l.size() || wide && i % 2 != 0; i++) {
            if (!wide || i % 2 == 0) {
                row = Ui.row(a);
                row.setGravity(Gravity.TOP);
                page.addView(row, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), a, 0, 0, 0, 12));
            }
            row.addView(i < l.size() ? card(l.get(i)) : new View(a), Ui.margins(Ui.lp(0, Ui.WRAP, 1), a, 0, 0, wide && i % 2 == 0 ? 12 : 0, 0));
        }
        Btn i = new Btn(a, "Open a pack file", R.drawable.ic_folder_open, Btn.GHOST).small();
        i.setOnClickListener(v -> bring());
        LinearLayout.LayoutParams g = Ui.margins(Ui.lp(Ui.WRAP, Ui.WRAP), a, 0, 6, 0, 0);
        g.gravity = Gravity.CENTER_HORIZONTAL;
        page.addView(i, g);
    }

    private View card(Stickers.Pack p) {
        LinearLayout c = Ui.column(a);
        c.setBackground(Ui.ripple(a, Ui.SURFACE, 16));
        c.setPadding(dp(16), dp(14), dp(10), dp(14));
        LinearLayout top = Ui.row(a);
        LinearLayout t = Ui.column(a);
        TextView n = Ui.text(a, p.name, 16.5f, Ui.FG, true);
        Form.ellipsize(n, 1);
        t.addView(n);
        int k = p.stickers.size(), loud = 0;
        for (Stickers.Sticker s : p.stickers) if (!s.sound.isEmpty()) loud++;
        int count = k, sound = loud;
        java.util.function.Function<Boolean, String> say = in -> (count == 0 ? "Empty" : count + (count == 1 ? " sticker" : " stickers")) + (sound > 0 ? ", " + sound + " with sound" : "")
                + (in ? ", in WhatsApp" : count > 0 && count < Stickers.LEAST ? ", " + (Stickers.LEAST - count) + " more to go" : "");
        TextView s = Ui.text(a, say.apply(false), 13, Ui.MUTED, false);
        new Thread(() -> {
            if (WhatsApp.has(a, p.id)) a.runOnUiThread(() -> {
                s.setText(say.apply(true));
                s.setTextColor(Ui.GREEN);
            });
        }).start();
        s.setPadding(0, dp(3), 0, 0);
        t.addView(s);
        top.addView(t, Ui.lp(0, Ui.WRAP, 1));
        top.addView(Ui.icon(a, R.drawable.ic_chevron_right, Ui.DIM, 20));
        c.addView(top);
        if (k > 0) {
            LinearLayout pics = Ui.row(a);
            int show = 5;
            for (int i = 0; i < show; i++) {
                if (i >= k) {
                    pics.addView(new View(a), Ui.margins(Ui.lp(0, 1, 1), a, 0, 0, 6, 0));
                    continue;
                }
                FrameLayout f = new FrameLayout(a);
                if (i == show - 1 && k > show) {
                    TextView more = Ui.text(a, "+" + (k - show + 1), 15, Ui.MUTED, true);
                    more.setGravity(Gravity.CENTER);
                    f.setBackground(Ui.round(a, Ui.RAISED, 10));
                    f.addView(more, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
                } else {
                    StickerView v = new StickerView(a);
                    v.show(Stickers.file(a, p, p.stickers.get(i)), dp(64));
                    f.addView(v, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
                }
                pics.addView(f, Ui.margins(Ui.lp(0, dp(58), 1), a, 0, 0, 6, 0));
            }
            c.addView(pics, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), a, 0, 12, 0, 0));
        }
        c.setContentDescription("Open pack " + p.name);
        Ui.press(c);
        c.setOnClickListener(v -> open(p));
        return c;
    }

    private void open(Stickers.Pack p) {
        a.startActivity(new Intent(a, PackActivity.class).putExtra(PackActivity.EXTRA_PACK, p.id));
    }

    /** Straight to the choices, in the pack used last. */
    static void first(Activity a) {
        Stickers.Pack p = StickerSheet.usual(a, null);
        if (p == null) try {
            p = Stickers.create(a, "");
        } catch (java.io.IOException e) {
            Snack.show(a, "The pack couldn't be saved. Is the phone full?");
            return;
        }
        a.startActivity(new Intent(a, PackActivity.class).putExtra(PackActivity.EXTRA_PACK, p.id).putExtra(PackActivity.EXTRA_ADD, true));
    }

    private void bring() {
        try {
            a.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), REQ_IMPORT);
        } catch (Exception e) {
            Snack.show(a, "No app on this phone can pick files");
        }
    }
}
