package com.ytdlpstudio;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/** What the editor can do with pictures: canvas, collage, cutting out, retouching, drawing, colours and effects. */
final class PhotoTools {
    private final StudioActivity s;

    PhotoTools(StudioActivity s) {
        this.s = s;
    }

    private int dp(float v) {
        return Ui.dp(s, v);
    }

    private Project p() {
        return s.project();
    }

    private boolean photo() {
        return p().kind.equals("photo");
    }

    /** Size of the canvas in pixels. */
    float[] canvasSize() {
        if (photo()) return new float[]{p().pw, p().ph};
        int[] z = p().size(1080);
        return new float[]{z[0], z[1]};
    }

    // ───────────────────────────────────────────── files
    static Bitmap open(String path, boolean mutable) throws IOException {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inMutable = mutable;
        o.inPreferredConfig = Bitmap.Config.ARGB_8888;
        Bitmap b = BitmapFactory.decodeFile(path, o);
        if (b == null) throw new IOException("This picture can't be read.");
        return b.getConfig() == Bitmap.Config.ARGB_8888 ? b : b.copy(Bitmap.Config.ARGB_8888, mutable);
    }

    private File store(Bitmap b, boolean alpha) throws IOException {
        File f = new File(Projects.media(s, p().id), Project.newId() + (alpha ? ".png" : ".jpg"));
        try (OutputStream os = new FileOutputStream(f)) {
            b.compress(alpha ? Bitmap.CompressFormat.PNG : Bitmap.CompressFormat.JPEG, 96, os);
        }
        return f;
    }

    // ───────────────────────────────────────────── painting
    void cutOut() {
        Project.Layer l = s.layer();
        if (l == null) return;
        String from = l.orig.isEmpty() ? l.path : l.orig, now = l.path;
        s.work("Opening the picture", (progress, stop) -> new Bitmap[]{open(from, false), from.equals(now) ? null : open(now, false)}, b ->
                BrushDialog.show(s, BrushView.CUT, b[0], b[1], v -> {
                    float[] left = v.left();
                    if (left == null) {
                        s.say("Nothing would be left of the picture, so it wasn't changed");
                        return;
                    }
                    s.work("Cutting out", (progress, stop) -> store(v.cut(), true), f -> {
                        s.change(() -> {
                            Project.Layer k = s.layer();
                            if (k == null) return;
                            float[] z = canvasSize();
                            k.orig = from;
                            k.path = f.getAbsolutePath();
                            Frame.crop(k, left, z[0], z[1]);
                        });
                        s.inspect();
                    });
                }));
    }

    void retouch() {
        Project.Layer l = s.layer();
        if (l == null) return;
        String now = l.path;
        s.work("Opening the picture", (progress, stop) -> open(now, true), b ->
                BrushDialog.show(s, BrushView.RETOUCH, b, null, v -> s.work("Saving", (progress, stop) -> store(v.base, v.base.hasAlpha()), f -> {
                    s.change(() -> {
                        Project.Layer k = s.layer();
                        if (k != null) k.path = f.getAbsolutePath();
                    });
                    s.inspect();
                })));
    }

    void draw() {
        int[] z = photo() ? new int[]{p().pw, p().ph} : p().size(1080);
        float k = Math.min(1, 2048f / Math.max(z[0], z[1]));
        s.player().snapshot(Math.max(1, Math.round(z[0] * k)), Math.max(1, Math.round(z[1] * k)), b -> {
            if (b == null) {
                s.say("The picture couldn't be opened for drawing");
                return;
            }
            BrushDialog.show(s, BrushView.DRAW, b, null, v -> {
                float[] in = v.inked();
                if (in == null) return;
                s.work("Adding the drawing", (progress, stop) -> store(v.ink(), true), f -> {
                    Project.Layer l = new Project.Layer();
                    l.kind = "image";
                    l.name = "Drawing";
                    l.path = f.getAbsolutePath();
                    l.w = v.ink().getWidth();
                    l.h = v.ink().getHeight();
                    s.time(l);
                    float[] c = canvasSize();
                    s.change(() -> {
                        p().layers.add(l);
                        Frame.fit(l, true, c[0], c[1]);
                        Frame.crop(l, in, c[0], c[1]);
                    });
                    s.onSelect("layer", l.id);
                });
            });
        });
    }

    // ───────────────────────────────────────────── cropping
    void cropLayer() {
        Project.Layer l = s.layer();
        if (l == null) return;
        double[] r = {l.crop[0], l.crop[1], l.crop[2], l.crop[3]};
        s.work("Opening the picture", (progress, stop) -> {
            BitmapFactory.Options o = new BitmapFactory.Options();
            while (Math.max(l.w, l.h) / o.inSampleSize > 2400 || o.inSampleSize == 0) o.inSampleSize = Math.max(1, o.inSampleSize * 2);
            Bitmap b = BitmapFactory.decodeFile(l.path, o);
            if (b == null) throw new IOException("This picture can't be read.");
            return b;
        }, b -> CropDialog.show(s, b, l.w, l.h, CropMath.isFull(r) ? null : new CropDialog.Crop(r, 0, "Free", 0, 0), c -> s.change(() -> {
            Project.Layer k = s.layer();
            if (k == null) return;
            float[] z = canvasSize();
            double[] q = c == null || c.rect == null ? new double[]{0, 0, 1, 1} : c.rect;
            Frame.crop(k, new float[]{(float) q[0], (float) q[1], (float) q[2], (float) q[3]}, z[0], z[1]);
        })));
    }

    void cropAll() {
        float k = Math.min(1, 2048f / Math.max(p().pw, p().ph));
        s.player().snapshot(Math.max(1, Math.round(p().pw * k)), Math.max(1, Math.round(p().ph * k)), b -> {
            if (b != null) CropDialog.show(s, b, p().pw, p().ph, null, c -> {
                if (c == null || c.rect == null && c.outW == 0) return;
                double[] q = c.rect == null ? new double[]{0, 0, 1, 1} : c.rect;
                s.change(() -> {
                    Project p = p();
                    int w = Math.max(8, (int) Math.round(q[2] * p.pw)), h = Math.max(8, (int) Math.round(q[3] * p.ph));
                    Frame.canvas(p, w, h, (float) (q[0] * p.pw), (float) (q[1] * p.ph), 1);
                    if (c.outW > 0) Frame.size(p, Math.min(Frame.BIGGEST, c.outW), Math.min(Frame.BIGGEST, c.outH));
                    p.grid = "";
                });
                s.inspect();
            });
        });
    }

    // ───────────────────────────────────────────── canvas
    private Project start;
    private String ours = "";

    /** Shapes are always worked out from how things were before, so trying a few doesn't shrink the picture. */
    private void shape(double ratio) {
        Project p = p();
        if (start == null || !ours.equals(p.json())) start = p.copy();
        p.pw = start.pw;
        p.ph = start.ph;
        for (Project.Layer l : p.layers) for (Project.Layer o : start.layers) if (o.id.equals(l.id)) {
            l.x = o.x;
            l.y = o.y;
            l.scale = o.scale;
        }
        if (ratio > 0) Frame.shape(p, ratio);
        if (!p.grid.isEmpty()) Frame.collage(p);
        ours = p.json();
    }

    private static final String[] SHAPES = {"As it was", "1:1", "4:5", "9:16", "16:9", "3:4", "4:3", "2:3", "3:2", "A4"};

    View canvas() {
        LinearLayout box = Ui.column(s);
        box.setPadding(0, dp(10), 0, dp(10));
        LinearLayout row = Ui.row(s);
        CropDialog.Shape[] all = new CropDialog.Shape[SHAPES.length];
        TextView size = Ui.text(s, "", 14, Ui.MUTED, false);
        Runnable show = () -> size.setText(p().pw + " × " + p().ph + " pixels");
        for (int i = 0; i < all.length; i++) {
            int n = i;
            String[] r = SHAPES[i].split(":");
            double ratio = i == 0 ? 0 : SHAPES[i].equals("A4") ? 1 / Math.sqrt(2) : Double.parseDouble(r[0]) / Double.parseDouble(r[1]);
            all[i] = new CropDialog.Shape(s, SHAPES[i], i == 0 ? -1 : ratio);
            all[i].setSelected(i > 0 && Math.abs(p().aspect() - ratio) < .003);
            all[i].setOnClickListener(v -> {
                Ui.tick(v);
                for (int j = 0; j < all.length; j++) all[j].setSelected(j == n);
                s.set(() -> shape(ratio));
                show.run();
                s.restage();
                s.touched();
            });
            row.addView(all[i], Ui.margins(Ui.lp(dp(i == 0 ? 78 : 62), dp(74)), s, 0, 0, 4, 0));
        }
        HorizontalScrollView h = new HorizontalScrollView(s);
        h.setHorizontalScrollBarEnabled(false);
        h.setClipToPadding(false);
        h.setPadding(dp(12), 0, dp(12), 0);
        h.addView(row);
        box.addView(h);
        LinearLayout sr = Ui.row(s);
        show.run();
        sr.addView(size, Ui.lp(0, Ui.WRAP, 1));
        Btn own = new Btn(s, "Own size", R.drawable.ic_pencil, Btn.TONAL).small();
        own.setOnClickListener(v -> ownSize(show));
        sr.addView(own);
        box.addView(sr, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), s, 18, 8, 16, 0));

        box.addView(Ui.text(s, "Background", 14, Ui.MUTED, true), Ui.margins(Ui.lp(Ui.WRAP, Ui.WRAP), s, 18, 14, 16, 8));
        LinearLayout more = Ui.column(s);
        java.util.function.IntConsumer fill = i -> {
            more.removeAllViews();
            if (i == 0) return;
            more.addView(Chips.colors(s, false, p().backColor, c -> {
                s.set(() -> p().backColor = c);
                s.touched();
            }));
            if (i == 2) more.addView(Chips.colors(s, false, p().backColor2, c -> {
                s.set(() -> p().backColor2 = c);
                s.touched();
            }), Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), s, 0, 8, 0, 0));
        };
        int now = p().clear ? 0 : p().backColor2 != 0 ? 2 : 1;
        box.addView(Chips.words(s, new String[]{"Transparent", "Colour", "Two colours", "Blurred photo"}, now, null, i -> {
            if (i == 3) {
                blurredBack();
                return;
            }
            s.set(() -> {
                p().clear = i == 0;
                if (i == 1) p().backColor2 = 0;
                if (i == 2 && p().backColor2 == 0) {
                    if (p().backColor == 0xFF000000) p().backColor = 0xFF6C7BFF;
                    p().backColor2 = 0xFFFF6FA3;
                }
            });
            fill.accept(i);
            s.touched();
        }));
        fill.accept(now);
        box.addView(more, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), s, 0, 10, 0, 0));
        return box;
    }

    private void ownSize(Runnable then) {
        Sheet q = new Sheet(s).title("Canvas size").message("In pixels. The pictures on it keep their shape.");
        LinearLayout r = Ui.row(s);
        EditText w = Ui.edit(s, "Width", false), h = Ui.edit(s, "Height", false);
        for (EditText e : new EditText[]{w, h}) {
            e.setInputType(InputType.TYPE_CLASS_NUMBER);
            e.setGravity(Gravity.CENTER);
        }
        w.setText(String.valueOf(p().pw));
        h.setText(String.valueOf(p().ph));
        r.addView(w, Ui.lp(0, Ui.WRAP, 1));
        r.addView(Ui.text(s, "  ×  ", 18, Ui.FG, true));
        r.addView(h, Ui.lp(0, Ui.WRAP, 1));
        q.add(r);
        q.button("Apply", 0, Btn.PRIMARY, null).setOnClickListener(v -> {
            int a = (int) EditEngine.num(w.getText().toString(), 0), b = (int) EditEngine.num(h.getText().toString(), 0);
            if (a < 16 || b < 16 || a > Frame.BIGGEST || b > Frame.BIGGEST) {
                (a < 16 || a > Frame.BIGGEST ? w : h).setError("From 16 to " + Frame.BIGGEST);
                return;
            }
            s.set(() -> {
                Frame.size(p(), a, b);
                if (!p().grid.isEmpty()) Frame.collage(p());
            });
            then.run();
            s.restage();
            s.touched();
            q.close();
        });
        q.show();
    }

    /** Fills the space around the photo with a large, soft copy of it. */
    private void blurredBack() {
        Project.Layer from = base();
        if (from == null) {
            s.say("Add a photo first");
            return;
        }
        s.set(() -> {
            p().layers.removeIf(l -> l.name.equals("Blurred background"));
            Project.Layer b = Project.copy(from);
            b.id = Project.newId();
            b.name = "Blurred background";
            b.locked = true;
            b.soft = .55f;
            b.round = b.border = b.drop = 0;
            b.blend = 0;
            b.opacity = 1;
            Frame.fit(b, true, p().pw, p().ph);
            b.scale *= 1.12f;
            p().layers.add(0, b);
        });
        s.touched();
    }

    /** The photo at the bottom, which tools use while nothing is selected. */
    Project.Layer base() {
        for (Project.Layer l : p().layers) if (l.kind.equals("image") && !l.hidden && !l.name.equals("Blurred background")) return l;
        return null;
    }

    // ───────────────────────────────────────────── collage
    View collage() {
        int n = 0;
        for (Project.Layer l : p().layers) if (l.kind.equals("image") && !l.hidden) n++;
        LinearLayout box = Ui.column(s);
        box.setPadding(0, dp(10), 0, dp(6));
        if (n < 2) {
            TextView t = Ui.text(s, "A collage needs at least two photos. Pick a few and they're arranged for you.", 14.5f, Ui.MUTED, false);
            box.addView(t, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), s, 20, 6, 20, 14));
            Btn b = new Btn(s, "Add photos", R.drawable.ic_images, Btn.PRIMARY).small();
            b.setOnClickListener(v -> s.pickForCollage());
            box.addView(b, Ui.margins(Ui.lp(Ui.WRAP, Ui.WRAP), s, 20, 0, 20, 10));
            return box;
        }
        List<String> g = Frame.grids(Math.min(9, n));
        String[] names = new String[g.size()];
        Bitmap[] art = new Bitmap[names.length];
        int sel = g.indexOf(p().grid);
        float a = (float) p().aspect();
        int W = Math.round(a >= 1 ? 96 : 96 * a), H = Math.round(a >= 1 ? 96 / a : 96);
        Paint q = new Paint(Paint.ANTI_ALIAS_FLAG);
        for (int i = 0; i < names.length; i++) {
            names[i] = String.valueOf(i + 1);
            art[i] = Bitmap.createBitmap(120, 120, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(art[i]);
            c.translate((120 - W) / 2f, (120 - H) / 2f);
            q.setColor(Ui.MUTED);
            for (float[] r : Frame.cells(g.get(i), W, H, .05f)) c.drawRoundRect(new RectF(r[0], r[1], r[0] + r[2], r[1] + r[3]), 3, 3, q);
        }
        box.addView(Chips.pictures(s, names, null, art, sel, 62, 62, i -> {
            s.set(() -> {
                p().grid = g.get(i);
                Frame.collage(p());
            });
            s.touched();
        }));
        Form f = s.form(box);
        f.slider("Space between", 0, 80, 1, "", 20, true, () -> String.valueOf(Math.round(p().gridGap * 1000)), v -> s.set(() -> {
            p().gridGap = (float) EditEngine.num(v, 20) / 1000;
            Frame.collage(p());
        }));
        f.slider("Round corners", 0, 100, 1, "%", 0, true, () -> String.valueOf(Math.round(p().gridRound * 200)), v -> s.set(() -> {
            p().gridRound = (float) EditEngine.num(v, 0) / 200;
            Frame.collage(p());
        }));
        return box;
    }

    // ───────────────────────────────────────────── looks
    static final String[] BANDS = {"Red", "Orange", "Yellow", "Green", "Aqua", "Blue", "Purple", "Pink"};
    private static final int[] BAND_COLORS = {0xFFFF5A4F, 0xFFFF9F43, 0xFFF6D945, 0xFF45C86A, 0xFF2ED3C6, 0xFF3D7BFF, 0xFFA45BFF, 0xFFFF6FC0};

    View colours() {
        Project.Look k = s.look();
        if (k == null) return null;
        LinearLayout box = Ui.column(s), one = Ui.column(s);
        box.setPadding(0, dp(10), 0, dp(6));
        LinearLayout row = Ui.row(s);
        View[] dots = new View[8];
        java.util.function.IntConsumer show = b -> {
            for (int i = 0; i < 8; i++) dots[i].setForeground(i == b ? Ui.round(s, 0, 20, Ui.FG, 3) : null);
            one.removeAllViews();
            Form f = s.form(one);
            String[] n = {"Shade", "Strength", "Lightness"};
            for (int i = 0; i < 3; i++) {
                int at = b * 3 + i;
                f.slider(n[i], -100, 100, 1, "", 0, true, () -> String.valueOf(Math.round(k.hsl[at] * 100)), v -> s.set(() -> k.hsl[at] = (float) EditEngine.num(v, 0) / 100));
            }
        };
        for (int i = 0; i < 8; i++) {
            int n = i;
            dots[i] = new View(s);
            dots[i].setBackground(Ui.round(s, BAND_COLORS[i], 20));
            dots[i].setContentDescription(BANDS[i] + " tones");
            Ui.press(dots[i]);
            dots[i].setOnClickListener(v -> {
                Ui.tick(v);
                show.accept(n);
            });
            row.addView(dots[i], Ui.margins(Ui.lp(dp(36), dp(36)), s, 0, 0, 9, 0));
        }
        HorizontalScrollView h = new HorizontalScrollView(s);
        h.setHorizontalScrollBarEnabled(false);
        h.setClipToPadding(false);
        h.setPadding(dp(16), 0, dp(16), 0);
        h.addView(row);
        box.addView(h);
        box.addView(one, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), s, 0, 6, 0, 0));
        show.accept(0);
        box.addView(reset(() -> k.hsl = new float[24], () -> show.accept(0)), Ui.margins(Ui.lp(Ui.WRAP, Ui.WRAP), s, 8, 0, 0, 0));
        return box;
    }

    private Btn reset(Runnable r, Runnable show) {
        Btn b = new Btn(s, "Reset", R.drawable.ic_undo_2, Btn.GHOST).small();
        b.setOnClickListener(v -> {
            s.set(r);
            show.run();
            s.touched();
        });
        return b;
    }

    View curves() {
        Project.Look k = s.look();
        if (k == null) return null;
        LinearLayout box = Ui.column(s);
        box.setPadding(0, dp(10), 0, dp(6));
        CurveView c = new CurveView(s, k.curve, s::ready, s::touched);
        LinearLayout top = Ui.row(s);
        top.addView(Chips.words(s, new String[]{"All", "Red", "Green", "Blue"}, 0, null, i -> {
            c.channel = i;
            c.invalidate();
        }), Ui.lp(0, Ui.WRAP, 1));
        View back = Ui.iconButton(s, R.drawable.ic_undo_2, "Reset curves");
        back.setOnClickListener(v -> {
            s.set(() -> c.v = k.curve = Project.STRAIGHT.clone());
            c.invalidate();
            s.touched();
        });
        top.addView(back, Ui.margins(Ui.lp(dp(46), dp(46)), s, 0, 0, 10, 0));
        box.addView(top);
        box.addView(c, Ui.margins(Ui.lp(Ui.MATCH, dp(172)), s, 6, 4, 6, 0));
        return box;
    }

    View blend() {
        Project.Layer l = s.layer();
        if (l == null) return null;
        LinearLayout box = Ui.column(s);
        box.setPadding(0, dp(10), 0, dp(4));
        s.form(box).slider("Opacity", 0, 100, 1, "%", 100, true, () -> String.valueOf(Math.round(l.opacity * 100)), v -> s.set(() -> l.opacity = (float) EditEngine.num(v, 100) / 100));
        box.addView(Ui.text(s, "Mixes with what's below", 14, Ui.MUTED, true), Ui.margins(Ui.lp(Ui.WRAP, Ui.WRAP), s, 18, 8, 16, 8));
        box.addView(Chips.words(s, Compositor.BLENDS, l.blend, null, i -> {
            s.set(() -> l.blend = i);
            s.touched();
        }));
        return box;
    }

    View frame() {
        Project.Layer l = s.layer();
        if (l == null) return null;
        LinearLayout box = Ui.column(s);
        box.setPadding(0, dp(4), 0, dp(8));
        Form f = s.form(box);
        f.slider("Round corners", 0, 100, 1, "%", 0, true, () -> String.valueOf(Math.round(l.round * 200)), v -> s.set(() -> l.round = (float) EditEngine.num(v, 0) / 200));
        f.slider("Border", 0, 100, 1, "%", 0, true, () -> String.valueOf(Math.round(l.border * 500)), v -> s.set(() -> l.border = (float) EditEngine.num(v, 0) / 500));
        box.addView(Chips.colors(s, false, l.borderColor, c -> {
            s.set(() -> {
                l.borderColor = c;
                if (l.border == 0) l.border = .03f;
            });
            s.touched();
        }));
        f.slider("Shadow", 0, 100, 1, "%", 0, true, () -> String.valueOf(Math.round(l.drop * 100)), v -> s.set(() -> l.drop = (float) EditEngine.num(v, 0) / 100));
        return box;
    }

    View effects() {
        Project.Layer l = s.layer();
        if (l == null) return null;
        LinearLayout box = Ui.column(s);
        box.setPadding(0, dp(4), 0, dp(8));
        Form f = s.form(box);
        f.slider("Blur", 0, 100, 1, "%", 0, true, () -> String.valueOf(Math.round(l.soft * 100)), v -> s.set(() -> l.soft = (float) EditEngine.num(v, 0) / 100));
        f.slider("Pixelate", 0, 100, 1, "%", 0, true, () -> String.valueOf(Math.round(l.pixel * 100)), v -> s.set(() -> l.pixel = (float) EditEngine.num(v, 0) / 100));
        return box;
    }

    // ───────────────────────────────────────────── layers
    void arrange(int by) {
        s.quick(() -> {
            Project.Layer l = s.layer();
            List<Project.Layer> all = p().layers;
            int i = all.indexOf(l);
            if (i < 0) return;
            all.remove(i);
            all.add(Math.max(0, Math.min(all.size(), by == 99 ? all.size() : by == -99 ? 0 : i + by)), l);
        });
    }

    void arrangeSheet() {
        Project.Layer l = s.layer();
        if (l == null) return;
        Sheet q = new Sheet(s).title("Arrange");
        q.item(R.drawable.ic_bring_to_front, "To the front", null, () -> arrange(99));
        q.item(R.drawable.ic_arrow_up, "One forward", null, () -> arrange(1));
        q.item(R.drawable.ic_arrow_down, "One back", null, () -> arrange(-1));
        q.item(R.drawable.ic_send_to_back, "To the back", null, () -> arrange(-99));
        q.divider();
        q.item(R.drawable.ic_shrink, "Fit inside the canvas", null, () -> fit(false));
        q.item(R.drawable.ic_expand, "Fill the canvas", null, () -> fit(true));
        q.show();
    }

    private void fit(boolean cover) {
        s.quick(() -> {
            Project.Layer l = s.layer();
            float[] z = canvasSize();
            if (l != null) Frame.fit(l, cover, z[0], z[1]);
        });
    }

    View layers() {
        LinearLayout box = Ui.column(s);
        box.addView(new LayerList(s));
        if (p().layers.size() > 1) {
            Btn b = new Btn(s, "Merge into one picture", R.drawable.ic_layers_2, Btn.TONAL).small();
            b.setOnClickListener(v -> merge());
            box.addView(b, Ui.margins(Ui.lp(Ui.WRAP, Ui.WRAP), s, 16, 4, 16, 12));
        }
        return box;
    }

    private void merge() {
        s.closePanel(true);
        s.player().snapshot(p().pw, p().ph, b -> {
            if (b == null) {
                s.say("The layers couldn't be merged");
                return;
            }
            boolean alpha = p().clear;
            s.work("Merging", (progress, stop) -> store(b, alpha), f -> {
                Project.Layer l = new Project.Layer();
                l.kind = "image";
                l.name = "Merged";
                l.path = f.getAbsolutePath();
                l.w = p().pw;
                l.h = p().ph;
                l.len = 3 * Project.SEC;
                s.change(() -> {
                    p().layers.clear();
                    p().grid = "";
                    p().layers.add(l);
                    Frame.fit(l, true, p().pw, p().ph);
                });
                s.onSelect("layer", l.id);
            });
        });
    }

    // ───────────────────────────────────────────── saving
    private static final String[] FORMATS = {"png", "jpg", "webp"};

    void export() {
        s.closePanel(true);
        android.content.SharedPreferences pref = s.getSharedPreferences("export", android.content.Context.MODE_PRIVATE);
        int[] fmt = {pref.getInt("photo", p().clear ? 0 : 1)}, q = {pref.getInt("photoQuality", 92)};
        float[] k = {1};
        Project p = p();
        Sheet t = new Sheet(s).title("Export photo");
        t.item(R.drawable.ic_sticker, "Make a WhatsApp sticker", null, s::stickerSheet);
        t.divider();
        LinearLayout box = Ui.column(s), quality = Ui.column(s);
        TextView info = Ui.text(s, "", 14, Ui.MUTED, false);
        Runnable show = () -> {
            quality.setVisibility(fmt[0] == 0 ? View.GONE : View.VISIBLE);
            info.setText(Math.round(p.pw * k[0]) + " × " + Math.round(p.ph * k[0]) + " pixels. " + (!p.clear ? "" : fmt[0] == 1 ? "JPG can't be see-through: empty parts turn white. " : "See-through parts stay see-through. ") + "Saved to " + Storage.label(DownloadManager.get(s).destUri));
        };
        s.label(box, "Format");
        box.addView(Chips.words(s, new String[]{"PNG, perfect copy", "JPG, small file", "WebP, smallest"}, fmt[0], null, i -> {
            fmt[0] = i;
            show.run();
        }));
        s.label(box, "Size");
        List<Float> ks = new ArrayList<>();
        List<String> names = new ArrayList<>();
        for (float f : new float[]{.25f, .5f, 1, 2}) if (Math.max(p.pw, p.ph) * f <= Frame.BIGGEST && Math.min(p.pw, p.ph) * f >= 16) {
            ks.add(f);
            names.add(f == .25f ? "Quarter" : f == .5f ? "Half" : f == 1 ? "Full" : "Double");
        }
        box.addView(Chips.words(s, names.toArray(new String[0]), ks.indexOf(1f), null, i -> {
            k[0] = ks.get(i);
            show.run();
        }));
        new Form(s, quality, show).slider("Quality", 40, 100, 1, "%", 92, true, () -> String.valueOf(q[0]), v -> q[0] = (int) EditEngine.num(v, 92));
        box.addView(quality, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), s, 0, 8, 0, 0));
        t.body.addView(box);
        t.body.addView(info, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), s, 20, 16, 20, 8));
        show.run();
        t.button("Export", R.drawable.ic_upload, Btn.PRIMARY, () -> {
            pref.edit().putInt("photo", fmt[0]).putInt("photoQuality", q[0]).apply();
            s.player().snapshot(Math.max(1, Math.round(p.pw * k[0])), Math.max(1, Math.round(p.ph * k[0])), b -> {
                if (b == null) {
                    s.say("The phone couldn't make a picture this big. Try a smaller size.");
                    return;
                }
                save(b, fmt[0], q[0]);
            });
        });
        t.show();
    }

    @SuppressWarnings("deprecation")
    private void save(Bitmap b, int fmt, int q) {
        String dest = DownloadManager.get(s).destUri, name = p().name.replaceAll("[\\\\/:*?\"<>|]", "_").trim();
        s.work("Exporting", (progress, stop) -> {
            Bitmap o = b;
            if (fmt == 1 && b.hasAlpha()) {
                o = Bitmap.createBitmap(b.getWidth(), b.getHeight(), Bitmap.Config.ARGB_8888);
                Canvas c = new Canvas(o);
                c.drawColor(0xFFFFFFFF);
                c.drawBitmap(b, 0, 0, null);
            }
            File dir = new File(s.getCacheDir(), "export"), f = new File(dir, name + "." + FORMATS[fmt]);
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
            try {
                try (OutputStream os = new FileOutputStream(f)) {
                    if (!o.compress(fmt == 0 ? Bitmap.CompressFormat.PNG : fmt == 1 ? Bitmap.CompressFormat.JPEG : Bitmap.CompressFormat.WEBP, q, os)) throw new IOException("The picture couldn't be written.");
                }
                return Storage.save(s, f, dest);
            } finally {
                Storage.deleteTree(dir);
            }
        }, out -> s.exported(out, dest));
    }
}
