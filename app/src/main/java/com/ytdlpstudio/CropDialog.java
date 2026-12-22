package com.ytdlpstudio;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.text.InputType;
import android.view.Gravity;
import android.widget.Button;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Full-screen crop editor: drag the rectangle, pick a shape, or type an exact size. */
final class CropDialog {
    /** rect = null means "no crop". outW/outH = 0 unless an exact pixel size was asked for. */
    static final class Crop {
        final double[] rect;
        final double ratio;
        final String shape;
        final int outW, outH;

        Crop(double[] rect, double ratio, String shape, int outW, int outH) {
            this.rect = rect;
            this.ratio = ratio;
            this.shape = shape;
            this.outW = outW;
            this.outH = outH;
        }
    }

    interface Done {
        void onCrop(Crop c);
    }

    private static final Object[][] SHAPES = {
            {"Free", 0.0}, {"9:16", 9 / 16.0}, {"1:1", 1.0}, {"4:5", 4 / 5.0}, {"16:9", 16 / 9.0}, {"4:3", 4 / 3.0},
            {"3:4", 3 / 4.0}, {"21:9", 21 / 9.0}};
    private static final String[] USES = {"Any shape", "TikTok, Reels, Shorts, Stories", "Square post", "Instagram portrait post", "YouTube, TV",
            "Classic TV", "Portrait photo", "Cinema"};

    private final Activity a;
    private final String path;
    private final Dialog dlg;
    private final CropView view;
    private final TextView info, use;
    private final Button[] chips = new Button[SHAPES.length + 1];
    private final ExecutorService grabber = Executors.newSingleThreadExecutor();
    private volatile int want;
    private int W, H, outW, outH;
    private String shape = "Free";

    static void show(Activity a, String path, EditEngine.MediaInfo m, double at, Crop start, Done done) {
        new CropDialog(a, path, m, at, start, done);
    }

    private CropDialog(Activity a, String path, EditEngine.MediaInfo m, double at, Crop start, Done done) {
        this.a = a;
        this.path = path;
        W = m.dispW();
        H = m.dispH();
        dlg = new Dialog(a, R.style.Studio);
        LinearLayout root = Ui.column(a);
        root.setBackgroundColor(Ui.BG);

        LinearLayout top = Ui.row(a);
        top.setBackgroundColor(Ui.PANEL);
        top.setPadding(dp(10), dp(10), dp(10), dp(10));
        Button cancel = Ui.button(a, "Cancel", false);
        cancel.setOnClickListener(v -> dlg.dismiss());
        TextView title = Ui.text(a, "Crop", 18, Ui.FG, true);
        title.setGravity(Gravity.CENTER);
        Button ok = Ui.button(a, "Done", true);
        top.addView(cancel);
        top.addView(title, Ui.lp(0, Ui.WRAP, 1));
        top.addView(ok);
        root.addView(top);

        view = new CropView(a, true);
        view.setSize(W, H);
        root.addView(view, Ui.lp(Ui.MATCH, 0, 1));

        LinearLayout bottom = Ui.column(a);
        bottom.setBackgroundColor(Ui.PANEL);
        bottom.setPadding(dp(14), dp(12), dp(14), dp(14));
        LinearLayout ir = Ui.row(a);
        LinearLayout ic = Ui.column(a);
        info = Ui.text(a, "", 16, Ui.FG, true);
        use = Ui.text(a, "", 12.5f, Ui.MUTED, false);
        ic.addView(info);
        ic.addView(use);
        ir.addView(ic, Ui.lp(0, Ui.WRAP, 1));
        Button reset = Ui.button(a, "Remove crop", false);
        reset.setOnClickListener(v -> {
            dlg.dismiss();
            done.onCrop(null);
        });
        ir.addView(reset);
        bottom.addView(ir);

        LinearLayout row = Ui.row(a);
        for (int i = 0; i < SHAPES.length; i++) {
            int n = i;
            chips[i] = Ui.chip(a, (String) SHAPES[i][0], false);
            chips[i].setOnClickListener(v -> pick(n));
            row.addView(chips[i], Ui.margins(Ui.lp(Ui.WRAP, Ui.WRAP), a, 0, 0, 6, 0));
        }
        chips[SHAPES.length] = Ui.chip(a, "Custom…", false);
        chips[SHAPES.length].setOnClickListener(v -> custom());
        row.addView(chips[SHAPES.length]);
        HorizontalScrollView hs = new HorizontalScrollView(a);
        hs.setHorizontalScrollBarEnabled(false);
        hs.addView(row);
        bottom.addView(hs, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), a, 0, 12, 0, 0));

        double dur = m.duration == null ? 0 : m.duration;
        if (dur > 0.5) {
            TextView l = Ui.text(a, "Slide to check other moments of the video", 12.5f, Ui.MUTED, false);
            bottom.addView(l, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), a, 0, 12, 0, 0));
            SeekBar sb = new SeekBar(a);
            sb.setMax(1000);
            sb.setProgress((int) (at / dur * 1000));
            sb.setProgressTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
            sb.setThumbTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT_HI));
            sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar s, int p, boolean user) {
                    if (user) grab(Math.min(dur - 0.2, dur * p / 1000.0));
                }

                @Override
                public void onStartTrackingTouch(SeekBar s) {
                }

                @Override
                public void onStopTrackingTouch(SeekBar s) {
                }
            });
            bottom.addView(sb, Ui.lp(Ui.MATCH, dp(36)));
        }
        root.addView(bottom);

        if (start != null && start.rect != null) {
            view.rect = start.rect.clone();
            view.ratio = start.ratio;
            shape = start.shape;
            outW = start.outW;
            outH = start.outH;
        }
        view.onChange = this::update;
        update();
        ok.setOnClickListener(v -> {
            dlg.dismiss();
            boolean nothing = CropMath.isFull(view.rect) && outW == 0;
            done.onCrop(nothing ? null : new Crop(view.rect.clone(), view.ratio, shape, outW, outH));
        });
        dlg.setContentView(root);
        dlg.setOnDismissListener(d -> grabber.shutdownNow());
        dlg.show();
        grab(Math.max(0, dur > 0 ? Math.min(at, dur - 0.2) : at));
    }

    private int dp(float v) {
        return Ui.dp(a, v);
    }

    private void pick(int i) {
        shape = (String) SHAPES[i][0];
        outW = outH = 0;
        view.setRatio((Double) SHAPES[i][1]);
    }

    private void update() {
        int w = outW > 0 ? outW : CropMath.px(W, view.rect[2]), h = outH > 0 ? outH : CropMath.px(H, view.rect[3]);
        info.setText(w + " × " + h + (outW > 0 ? "" : "  ·  " + shape));
        String u = "Exact size, scaled to fit";
        boolean known = false;
        for (int i = 0; i < SHAPES.length; i++) {
            boolean sel = outW == 0 && shape.equals(SHAPES[i][0]);
            Ui.styleChip(a, chips[i], sel);
            if (sel) {
                u = USES[i];
                known = true;
            }
        }
        if (!known && outW == 0) u = "Your own shape";
        Ui.styleChip(a, chips[SHAPES.length], !known);
        use.setText(u);
    }

    private void custom() {
        LinearLayout box = Ui.column(a);
        box.setPadding(dp(22), dp(8), dp(22), 0);
        box.addView(Ui.text(a, "Type a shape like 2 : 3, or an exact size in pixels like 1080 : 1350.", 13.5f, Ui.MUTED, false));
        LinearLayout r = Ui.row(a);
        EditText ew = Ui.edit(a, "Width", false), eh = Ui.edit(a, "Height", false);
        for (EditText e : new EditText[]{ew, eh}) {
            e.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
            e.setGravity(Gravity.CENTER);
        }
        r.addView(ew, Ui.lp(0, Ui.WRAP, 1));
        TextView c = Ui.text(a, "  :  ", 18, Ui.FG, true);
        r.addView(c);
        r.addView(eh, Ui.lp(0, Ui.WRAP, 1));
        box.addView(r, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), a, 0, 12, 0, 0));
        AlertDialog d = new AlertDialog.Builder(a).setTitle("Custom shape or size").setView(box)
                .setPositiveButton("Apply", null).setNegativeButton("Cancel", null).show();
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            double w = EditEngine.num(ew.getText().toString(), 0), h = EditEngine.num(eh.getText().toString(), 0);
            if (w <= 0 || h <= 0 || w / h > 20 || h / w > 20) {
                eh.setError("Enter two numbers that make a sensible shape");
                return;
            }
            boolean pixels = w >= 100 && h >= 100;
            if (pixels && (w > 7680 || h > 7680)) {
                eh.setError("The largest side can be 7680 pixels");
                return;
            }
            outW = pixels ? 2 * (int) Math.round(w / 2) : 0;
            outH = pixels ? 2 * (int) Math.round(h / 2) : 0;
            shape = EditEngine.g(w) + ":" + EditEngine.g(h);
            view.setRatio(pixels ? outW / (double) outH : w / h);
            d.dismiss();
        });
    }

    /** Loads a still frame; while dragging the slider only the newest request is decoded. */
    private void grab(double t) {
        int id = ++want;
        if (grabber.isShutdown()) return;
        grabber.execute(() -> {
            if (id != want) return;
            try {
                byte[] png = EditEngine.frame(a, path, t, Math.min(720, H));
                Bitmap b = png.length > 0 ? BitmapFactory.decodeByteArray(png, 0, png.length) : null;
                if (b != null) a.runOnUiThread(() -> view.setFrame(b));
            } catch (Exception ignored) {
                // the crop still works without a picture behind it
            }
        });
    }
}
