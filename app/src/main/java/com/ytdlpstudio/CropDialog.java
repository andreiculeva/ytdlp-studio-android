package com.ytdlpstudio;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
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
    private static final String[] USES = {"Any shape", "TikTok, Reels, Shorts and Stories", "Square post", "Instagram portrait post", "YouTube and TV",
            "Classic TV", "Portrait photo", "Cinema"};

    private final Activity a;
    private final String path;
    private final Dialog dlg;
    private final CropView view;
    private final TextView info, use;
    private final Shape[] chips = new Shape[SHAPES.length + 1];
    private final ExecutorService grabber = Executors.newSingleThreadExecutor();
    private volatile int want;
    private int W, H, outW, outH;
    private String shape = "Free";

    static void show(Activity a, String path, EditEngine.MediaInfo m, double at, Crop start, Done done) {
        new CropDialog(a, path, m, at, start, done);
    }

    /** The same for a picture that's already open. w and h are its full size. */
    static void show(Activity a, Bitmap pic, int w, int h, Crop start, Done done) {
        EditEngine.MediaInfo m = new EditEngine.MediaInfo();
        m.hasVideo = true;
        m.width = w;
        m.height = h;
        new CropDialog(a, null, m, 0, start, done).view.setFrame(pic);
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
        top.setPadding(dp(6), dp(6), dp(14), dp(6));
        View cancel = Ui.iconButton(a, R.drawable.ic_x, "Cancel");
        cancel.setOnClickListener(v -> dlg.dismiss());
        top.addView(cancel);
        LinearLayout tc = Ui.column(a);
        info = Ui.text(a, "", 17, Ui.FG, true);
        use = Ui.text(a, "", 13, Ui.MUTED, false);
        use.setPadding(0, dp(3), 0, 0);
        tc.addView(info);
        tc.addView(use);
        top.addView(tc, Ui.margins(Ui.lp(0, Ui.WRAP, 1), a, 4, 0, 8, 0));
        Btn ok = new Btn(a, "Done", 0, Btn.PRIMARY).small();
        top.addView(ok, Ui.lp(Ui.WRAP, dp(40)));
        root.addView(top);

        view = new CropView(a, true);
        view.setSize(W, H);
        root.addView(view, Ui.lp(Ui.MATCH, 0, 1));

        LinearLayout bottom = Ui.column(a);
        bottom.setPadding(0, dp(8), 0, dp(14));
        LinearLayout row = Ui.row(a);
        row.setPadding(dp(14), 0, dp(14), 0);
        for (int i = 0; i < chips.length; i++) {
            int n = i;
            boolean own = i == SHAPES.length;
            chips[i] = new Shape(a, own ? "Custom" : (String) SHAPES[i][0], own ? -1 : (Double) SHAPES[i][1]);
            chips[i].setOnClickListener(v -> {
                Ui.tick(v);
                if (own) custom();
                else pick(n);
            });
            row.addView(chips[i], Ui.margins(Ui.lp(dp(66), dp(76)), a, 0, 0, 6, 0));
        }
        HorizontalScrollView hs = new HorizontalScrollView(a);
        hs.setHorizontalScrollBarEnabled(false);
        hs.addView(row);
        bottom.addView(hs);

        double dur = m.duration == null ? 0 : m.duration;
        if (dur > 0.5) {
            LinearLayout sr = Ui.row(a);
            sr.setPadding(dp(20), 0, dp(6), 0);
            sr.addView(Ui.icon(a, R.drawable.ic_film, Ui.MUTED, 20));
            SeekBar sb = Ui.seek(a);
            sb.setContentDescription("Check other moments of the video");
            sb.setMax(1000);
            sb.setProgress((int) (at / dur * 1000));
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
            sr.addView(sb, Ui.lp(0, dp(40), 1));
            bottom.addView(sr, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), a, 0, 8, 0, 0));
        }
        if (start != null) {
            Btn reset = new Btn(a, "Remove crop", R.drawable.ic_undo_2, Btn.TONAL);
            reset.setOnClickListener(v -> {
                dlg.dismiss();
                done.onCrop(null);
            });
            bottom.addView(reset, Ui.margins(Ui.lp(Ui.MATCH, dp(46)), a, 20, 8, 20, 0));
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
        info.setText(w + " × " + h);
        String u = "Exact size, scaled to fit";
        boolean known = false;
        for (int i = 0; i < SHAPES.length; i++) {
            boolean sel = outW == 0 && shape.equals(SHAPES[i][0]);
            chips[i].setSelected(sel);
            if (sel) {
                u = USES[i];
                known = true;
            }
        }
        if (!known && outW == 0) u = "Your own shape";
        chips[SHAPES.length].setSelected(!known);
        use.setText(u);
    }

    private void custom() {
        Sheet s = new Sheet(a).title("Custom shape or size").message("Type a shape like 2 : 3, or an exact size in pixels like 1080 : 1350.");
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
        s.add(r);
        s.button("Apply", 0, Btn.PRIMARY, null).setOnClickListener(v -> {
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
            s.close();
        });
        s.show();
    }

    /** Loads a still frame; while dragging the slider only the newest request is decoded. */
    private void grab(double t) {
        int id = ++want;
        if (path == null || grabber.isShutdown()) return;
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

    /** A choice drawn as the shape it gives. */
    static final class Shape extends LinearLayout {
        private final TextView label;
        private final View pic;
        private boolean on;

        Shape(Activity a, String name, double ratio) {
            super(a);
            setOrientation(VERTICAL);
            setGravity(Gravity.CENTER);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            pic = new View(a) {
                @Override
                protected void onDraw(Canvas c) {
                    float box = Ui.dp(a, 28), w = ratio >= 1 ? box : ratio > 0 ? (float) (box * ratio) : box * .9f, h = ratio > 1 ? (float) (box / ratio) : ratio > 0 ? box : box * .9f;
                    float l = (getWidth() - w) / 2, t = (getHeight() - h) / 2;
                    p.setColor(on ? Ui.ACCENT : Ui.MUTED);
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(Ui.dp(a, 1.8f));
                    if (ratio <= 0) p.setPathEffect(new android.graphics.DashPathEffect(new float[]{Ui.dp(a, ratio < 0 ? 2 : 5), Ui.dp(a, 3)}, 0));
                    c.drawRoundRect(l, t, l + w, t + h, Ui.dp(a, 3), Ui.dp(a, 3), p);
                }
            };
            addView(pic, Ui.lp(Ui.dp(a, 36), Ui.dp(a, 34)));
            label = Ui.text(a, name, 13, Ui.MUTED, true);
            label.setPadding(0, Ui.dp(a, 6), 0, 0);
            addView(label, Ui.lp(Ui.WRAP, Ui.WRAP));
            Ui.press(this);
            setSelected(false);
        }

        @Override
        public void setSelected(boolean s) {
            super.setSelected(s);
            on = s;
            setBackground(Ui.ripple(getContext(), s ? Ui.RAISED : 0, 12));
            label.setTextColor(s ? Ui.FG : Ui.MUTED);
            pic.invalidate();
        }
    }
}
