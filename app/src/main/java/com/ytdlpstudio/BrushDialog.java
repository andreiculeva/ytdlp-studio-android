package com.ytdlpstudio;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Bitmap;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.function.Consumer;

/** Full-screen painting: cutting things out, retouching, and drawing. */
final class BrushDialog {
    private final Activity a;
    private final Dialog dlg;
    private final BrushView view;
    private final LinearLayout options;
    private final ImageView undo;
    private ImageView redo;
    private final TextView hint;

    static void show(Activity a, int mode, Bitmap base, Bitmap current, Consumer<BrushView> done) {
        new BrushDialog(a, mode, base, current, done);
    }

    private BrushDialog(Activity a, int mode, Bitmap base, Bitmap current, Consumer<BrushView> done) {
        this.a = a;
        view = new BrushView(a, mode, base, current);
        String name = mode == BrushView.CUT ? "Cut out" : mode == BrushView.RETOUCH ? "Retouch" : "Draw";
        dlg = new Dialog(a, R.style.Studio) {
            @Override
            public void onBackPressed() {
                leave();
            }
        };
        LinearLayout root = Ui.column(a);
        root.setBackgroundColor(Ui.BG);
        LinearLayout top = Ui.row(a);
        top.setPadding(dp(6), dp(5), dp(14), dp(5));
        View x = Ui.iconButton(a, R.drawable.ic_x, "Cancel");
        x.setOnClickListener(v -> leave());
        top.addView(x);
        TextView t = Ui.text(a, name, 17, Ui.FG, true);
        top.addView(t, Ui.margins(Ui.lp(0, Ui.WRAP, 1), a, 4, 0, 8, 0));
        undo = Ui.iconButton(a, R.drawable.ic_undo_2, "Undo stroke");
        undo.setOnClickListener(v -> view.undo());
        top.addView(undo);
        if (mode == BrushView.DRAW) {
            redo = Ui.iconButton(a, R.drawable.ic_redo_2, "Redo stroke");
            redo.setOnClickListener(v -> view.redo());
            top.addView(redo);
        }
        Btn ok = new Btn(a, "Done", 0, Btn.PRIMARY).small();
        ok.setOnClickListener(v -> {
            if (view.busy) return;
            dlg.dismiss();
            if (view.touched()) done.accept(view);
        });
        top.addView(ok, Ui.margins(Ui.lp(Ui.WRAP, dp(40)), a, 8, 0, 0, 0));
        root.addView(top);
        root.addView(view, Ui.lp(Ui.MATCH, 0, 1));
        LinearLayout low = Ui.column(a);
        low.setPadding(0, dp(12), 0, dp(12));
        if (mode == BrushView.CUT) {
            LinearLayout quick = Ui.row(a);
            Btn auto = new Btn(a, "Find the subject", R.drawable.ic_scan_face, Btn.TONAL).small();
            auto.setOnClickListener(v -> auto());
            quick.addView(auto);
            quick.addView(new View(a), Ui.lp(0, 1, 1));
            View inv = Ui.iconButton(a, R.drawable.ic_contrast, "Swap kept and removed");
            inv.setOnClickListener(v -> view.invert());
            quick.addView(inv);
            View res = Ui.iconButton(a, R.drawable.ic_refresh_ccw, "Bring everything back");
            res.setOnClickListener(v -> view.reset());
            quick.addView(res);
            low.addView(quick, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), a, 16, 0, 8, 12));
        }
        int[] tools = mode == BrushView.CUT ? new int[]{BrushView.ERASE, BrushView.RESTORE, BrushView.WAND, BrushView.CUT_OUTLINE, BrushView.KEEP_OUTLINE}
                : mode == BrushView.RETOUCH ? new int[]{BrushView.REMOVE, BrushView.BLUR, BrushView.MOSAIC}
                : new int[]{BrushView.PEN, BrushView.MARKER, BrushView.NEON, BrushView.DASHES, BrushView.LINE, BrushView.ARROW, BrushView.BOX, BrushView.CIRCLE, BrushView.RUB};
        String[] names = mode == BrushView.CUT ? new String[]{"Erase", "Restore", "Wand", "Cut shape", "Keep shape"} : mode == BrushView.RETOUCH ? new String[]{"Remove", "Blur", "Pixelate"}
                : new String[]{"Pen", "Marker", "Neon", "Dashes", "Line", "Arrow", "Box", "Circle", "Eraser"};
        int[] icons = mode == BrushView.CUT ? new int[]{R.drawable.ic_eraser, R.drawable.ic_brush, R.drawable.ic_wand_sparkles, R.drawable.ic_lasso, R.drawable.ic_lasso_select}
                : mode == BrushView.RETOUCH ? new int[]{R.drawable.ic_bandage, R.drawable.ic_droplets, R.drawable.ic_grid_3x3}
                : new int[]{R.drawable.ic_pen_line, R.drawable.ic_highlighter, R.drawable.ic_zap, R.drawable.ic_ellipsis, R.drawable.ic_slash, R.drawable.ic_arrow_up_right, R.drawable.ic_square, R.drawable.ic_circle, R.drawable.ic_eraser};
        low.addView(Chips.pictures(a, names, i -> icons[i], null, 0, 62, 48, i -> {
            view.tool = tools[i];
            view.invalidate();
            options();
        }));
        options = Ui.column(a);
        low.addView(options, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), a, 0, 8, 0, 0));
        hint = Ui.text(a, "", 13, Ui.MUTED, false);
        low.addView(hint, Ui.margins(Ui.lp(Ui.WRAP, Ui.WRAP), a, 20, 6, 20, 0));
        root.addView(low);
        view.changed = this::sync;
        view.trouble = s -> hint.setText(s);
        sync();
        options();
        dlg.setContentView(root);
        dlg.show();
    }

    private int dp(float v) {
        return Ui.dp(a, v);
    }

    private void sync() {
        enable(undo, view.canUndo());
        if (redo != null) enable(redo, view.canRedo());
    }

    private static void enable(View v, boolean on) {
        v.setEnabled(on);
        v.setAlpha(on ? 1 : .32f);
    }

    private void leave() {
        if (!view.touched()) dlg.dismiss();
        else Sheet.confirm(a, "Leave without keeping this?", "What you painted here is thrown away.", "Leave", dlg::dismiss);
    }

    private void options() {
        options.removeAllViews();
        Form f = new Form(a, options, view::preview);
        int t = view.tool;
        if (t == BrushView.WAND) {
            f.slider("Range", 0, 100, 1, "%", 30, true, () -> String.valueOf(Math.round(view.range * 100)), v -> view.range = (float) EditEngine.num(v, 30) / 100);
            hint.setText("Tap a colour to remove everything like it that touches that spot.");
            return;
        }
        if (t == BrushView.CUT_OUTLINE || t == BrushView.KEEP_OUTLINE) {
            hint.setText(t == BrushView.CUT_OUTLINE ? "Draw around what should go." : "Draw around what should stay.");
            return;
        }
        boolean draw = view.mode == BrushView.DRAW;
        f.slider("Size", draw ? 1 : 4, draw ? 60 : 140, 1, "", draw ? 8 : 34, true, () -> String.valueOf(Math.round(view.size)), v -> view.size = (float) EditEngine.num(v, 34));
        if (t == BrushView.ERASE || t == BrushView.RESTORE) f.slider("Soft edge", 0, 100, 1, "%", 30, true, () -> String.valueOf(Math.round(view.soft * 100)), v -> view.soft = (float) EditEngine.num(v, 30) / 100);
        if (t == BrushView.BLUR || t == BrushView.MOSAIC) f.slider("Strength", 0, 100, 1, "%", 50, true, () -> String.valueOf(Math.round(view.strength * 100)), v -> view.strength = (float) EditEngine.num(v, 50) / 100);
        if (draw && t != BrushView.RUB) options.addView(Chips.colors(a, false, view.color, c -> view.color = c), Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), a, 0, 6, 0, 0));
        hint.setText(t == BrushView.REMOVE ? "Paint over something, like a sign or a spot. It disappears when you lift your finger." : "Two fingers zoom and move the picture.");
    }

    private void auto() {
        if (view.busy) return;
        view.busy = true;
        view.invalidate();
        sync();
        hint.setText("Looking for the subject");
        Bitmap b = view.base;
        float k = Math.min(1, 1280f / Math.max(b.getWidth(), b.getHeight()));
        if (Math.min(b.getWidth(), b.getHeight()) * k < 520) k = 520f / Math.min(b.getWidth(), b.getHeight());        // it needs a certain size to see well
        Bitmap s = Bitmap.createScaledBitmap(b, Math.max(1, Math.round(b.getWidth() * k)), Math.max(1, Math.round(b.getHeight() * k)), true);
        if (s.getConfig() != Bitmap.Config.ARGB_8888) s = s.copy(Bitmap.Config.ARGB_8888, false);
        Runnable end = () -> {
            view.busy = false;
            view.invalidate();
            sync();
        };
        Cutter.run(a, s, t -> {                                  // a download: painting by hand works meanwhile
            end.run();
            hint.setText(t);
        }, (m, w, h) -> {
            if (!dlg.isShowing()) return;
            end.run();
            view.subject(m, w, h);
            hint.setText("Fix the edges with Erase and Restore if needed.");
        }, e -> {
            if (!dlg.isShowing()) return;
            end.run();
            if (e == null) {
                view.plainBackground();
                hint.setText("This phone lacks the Google services that recognise subjects, so only a plain background was removed. The other tools work as usual.");
            } else hint.setText(e);
        });
    }
}
