package com.ytdlpstudio;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;

import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/** Paint on a picture with one finger, zoom and move it with two. */
final class BrushView extends View {
    static final int CUT = 0, RETOUCH = 1, DRAW = 2;
    // tools
    static final int ERASE = 0, RESTORE = 1, WAND = 2, CUT_OUTLINE = 3, KEEP_OUTLINE = 4;
    static final int REMOVE = 10, BLUR = 11, MOSAIC = 12;
    static final int PEN = 20, MARKER = 21, NEON = 22, DASHES = 23, LINE = 24, ARROW = 25, BOX = 26, CIRCLE = 27, RUB = 28;

    /** One drawn line, in picture coordinates. */
    private static final class Stroke {
        int tool, color;
        float size;
        final Path path = new Path();
        float ax, ay, bx, by;
    }

    /** Something to put back: a piece of the mask or of the picture. */
    private static final class Step {
        byte[] mask;
        Bitmap pic;
        int l, t, r, b;
    }

    final int mode;
    final Bitmap base;
    final Mask mask;
    private final Bitmap maskPic;
    private Bitmap fx, ink;
    private final List<Stroke> strokes = new ArrayList<>(), undone = new ArrayList<>();
    private final ArrayDeque<Step> undo = new ArrayDeque<>();
    private byte[] was;
    int tool, color = 0xFFFF5A4F;
    /** Brush width in dp on screen; softness and range 0..1; strength of blur and mosaic 0..1. */
    float size = 34, soft = .3f, range = .3f, strength = .5f;
    private float fxFor = -1;
    private int fxTool = -1;
    /** Called when undo or redo becomes possible or impossible, and when slow work starts or ends. */
    Runnable changed = () -> {
    };
    java.util.function.Consumer<String> trouble = s -> {
    };
    volatile boolean busy;

    private final Paint pic = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG), in = new Paint(Paint.FILTER_BITMAP_FLAG), checks = new Paint(), ring = new Paint(Paint.ANTI_ALIAS_FLAG), red = new Paint(Paint.FILTER_BITMAP_FLAG), ghost = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final RectF img = new RectF();
    private final Matrix m = new Matrix();
    private float zoom, panX, panY;
    private boolean placed;
    private final float d;
    private final Handler main = new Handler(Looper.getMainLooper());

    BrushView(Context c, int mode, Bitmap base, Bitmap current) {
        super(c);
        this.mode = mode;
        this.base = base;
        d = Ui.dp(c, 100) / 100f;
        float k = Math.min(1, 2048f / Math.max(base.getWidth(), base.getHeight()));
        int w = Math.max(1, Math.round(base.getWidth() * k)), h = Math.max(1, Math.round(base.getHeight() * k));
        if (mode == DRAW) {
            mask = null;
            maskPic = null;
            ink = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            tool = PEN;
            size = 8;
        } else {
            mask = new Mask(w, h, mode == CUT ? 255 : 0);
            maskPic = Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8);
            if (current != null) {
                Canvas q = new Canvas(maskPic);
                q.drawBitmap(current, null, new RectF(0, 0, w, h), pic);
                read(maskPic, mask.a);
            }
            sync();
            mask.clean();
            tool = mode == CUT ? ERASE : REMOVE;
        }
        in.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
        int s = Math.max(4, (int) (9 * d));
        Bitmap t = Bitmap.createBitmap(s * 2, s * 2, Bitmap.Config.ARGB_8888);
        for (int y = 0; y < s * 2; y++) for (int x = 0; x < s * 2; x++) t.setPixel(x, y, (x / s + y / s) % 2 == 0 ? 0xFF4A505A : 0xFF3B4048);
        checks.setShader(new BitmapShader(t, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT));
        red.setColor(0x99FF4438);
        ghost.setAlpha(70);
        ring.setStyle(Paint.Style.STROKE);
        Ui.ownEdges(this);
        setContentDescription("Picture");
    }

    /** Some phones pad the rows of these bitmaps. */
    private static void read(Bitmap b, byte[] to) {
        int row = b.getRowBytes(), w = b.getWidth(), h = b.getHeight();
        byte[] all = row == w ? to : new byte[row * h];
        b.copyPixelsToBuffer(ByteBuffer.wrap(all));
        if (row != w) for (int y = 0; y < h; y++) System.arraycopy(all, y * row, to, y * w, w);
    }

    private void sync() {
        int row = maskPic.getRowBytes();
        if (row == mask.w) maskPic.copyPixelsFromBuffer(ByteBuffer.wrap(mask.a));
        else {
            byte[] all = new byte[row * mask.h];
            for (int y = 0; y < mask.h; y++) System.arraycopy(mask.a, y * mask.w, all, y * row, mask.w);
            maskPic.copyPixelsFromBuffer(ByteBuffer.wrap(all));
        }
        invalidate();
    }

    // ───────────────────────────────────────────── view
    private float whole() {
        float pad = 14 * d;
        return Math.min((getWidth() - 2 * pad) / base.getWidth(), (getHeight() - 2 * pad) / base.getHeight());
    }

    private void place() {
        if (!placed && getWidth() > 0) {
            zoom = whole();
            panX = (getWidth() - base.getWidth() * zoom) / 2;
            panY = (getHeight() - base.getHeight() * zoom) / 2;
            placed = true;
        }
        m.setScale(zoom, zoom);
        m.postTranslate(panX, panY);
        img.set(panX, panY, panX + base.getWidth() * zoom, panY + base.getHeight() * zoom);
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        placed = false;
    }

    @Override
    protected void onDraw(Canvas c) {
        place();
        c.drawColor(Ui.BLACK);
        content(c);
        if (outline != null) {
            ring.setColor(Ui.BLACK);
            ring.setStrokeWidth(4 * d);
            c.drawPath(outline, ring);
            ring.setColor(Ui.ACCENT);
            ring.setStrokeWidth(2 * d);
            c.drawPath(outline, ring);
        }
        if (painting && brush()) {
            circle(c, lastX, lastY);
            float r = 58 * d, cx = lastX < getWidth() / 2f && lastY < 2 * r + 60 * d ? getWidth() - r - 14 * d : lastX >= getWidth() / 2f && lastY < 2 * r + 60 * d ? r + 14 * d : lastX < getWidth() / 2f ? getWidth() - r - 14 * d : r + 14 * d, cy = r + 14 * d;
            c.save();                                            // a close-up, because the finger covers what it paints
            Path p = new Path();
            p.addCircle(cx, cy, r, Path.Direction.CW);
            c.clipPath(p);
            c.drawColor(Ui.BLACK);
            c.translate(cx, cy);
            c.scale(1.8f, 1.8f);
            c.translate(-lastX, -lastY);
            content(c);
            circle(c, lastX, lastY);
            c.restore();
            ring.setColor(Ui.FG);
            ring.setStrokeWidth(2 * d);
            c.drawCircle(cx, cy, r, ring);
        } else if (System.currentTimeMillis() < showRing && brush()) {
            circle(c, getWidth() / 2f, getHeight() / 2f);
            postInvalidateDelayed(120);
        }
        if (busy) {
            float a = (System.currentTimeMillis() % 1000) / 1000f * 360, r = 22 * d;
            c.drawColor(0x66000000);
            ring.setColor(Ui.ACCENT);
            ring.setStrokeWidth(4 * d);
            ring.setStrokeCap(Paint.Cap.ROUND);
            c.drawArc(getWidth() / 2f - r, getHeight() / 2f - r, getWidth() / 2f + r, getHeight() / 2f + r, a, 250, false, ring);
            postInvalidateOnAnimation();
        }
    }

    private long showRing;

    /** Shows how big the brush is for a moment. */
    void preview() {
        showRing = System.currentTimeMillis() + 900;
        invalidate();
    }

    private void circle(Canvas c, float x, float y) {
        float r = size * d / 2;
        ring.setColor(0x99000000);
        ring.setStrokeWidth(3 * d);
        c.drawCircle(x, y, r, ring);
        ring.setColor(Ui.FG);
        ring.setStrokeWidth(1.4f * d);
        c.drawCircle(x, y, r, ring);
    }

    private boolean brush() {
        return tool <= RESTORE || tool >= REMOVE && tool <= MOSAIC || tool >= PEN && tool <= DASHES || tool == RUB;
    }

    private void content(Canvas c) {
        c.drawRect(img, checks);
        if (mode == DRAW) {
            c.drawBitmap(base, m, pic);
            c.saveLayer(img, null);
            c.drawBitmap(ink, null, img, pic);
            if (live != null) {
                c.concat(m);
                paint(c, live);
            }
            c.restore();
        } else if (mode == CUT) {
            if (tool == RESTORE || tool == KEEP_OUTLINE) c.drawBitmap(base, m, ghost);
            c.saveLayer(img, null);
            c.drawBitmap(base, m, pic);
            c.drawBitmap(maskPic, null, img, in);
            c.restore();
        } else {
            c.drawBitmap(base, m, pic);
            if (tool == REMOVE) c.drawBitmap(maskPic, null, img, red);
            else if (painting && fx != null) effect(c, img, true);
        }
    }

    /** The blurred or pixelated version, where the mask says so. */
    private void effect(Canvas c, RectF at, boolean screen) {
        c.saveLayer(at, over);
        pic.setFilterBitmap(tool == BLUR);
        c.drawBitmap(fx, null, at, pic);
        pic.setFilterBitmap(true);
        if (screen) c.drawBitmap(maskPic, null, at, in);
        else masked(c, at);
        c.restore();
    }

    private final Paint over = new Paint();

    {
        over.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP));          // see-through parts stay see-through
    }

    private void makeFx() {
        if (fx != null && fxFor == strength && fxTool == tool) return;
        fxFor = strength;
        fxTool = tool;
        int big = Math.max(base.getWidth(), base.getHeight());
        if (tool == MOSAIC) {
            float cells = 90 - 74 * strength;
            float k = cells / big;
            fx = Bitmap.createScaledBitmap(base, Math.max(1, Math.round(base.getWidth() * k)), Math.max(1, Math.round(base.getHeight() * k)), true);
            return;
        }
        float k = Math.min(1, 360f / big);
        int w = Math.max(2, Math.round(base.getWidth() * k)), h = Math.max(2, Math.round(base.getHeight() * k));
        Bitmap s = Bitmap.createScaledBitmap(base, w, h, true).copy(Bitmap.Config.ARGB_8888, true);
        int[] px = new int[w * h];
        s.getPixels(px, 0, w, 0, 0, w, h);
        int r = Math.max(1, Math.round((1 + 11 * strength)));
        for (int i = 0; i < 3; i++) {
            px = box(px, w, h, r);                               // blurs one way and turns the picture; twice = both ways, upright again
            px = box(px, h, w, r);
        }
        s.setPixels(px, 0, w, 0, 0, w, h);
        fx = s;
    }

    static int[] box(int[] px, int w, int h, int r) {
        int[] o = new int[px.length];
        int n = 2 * r + 1;
        for (int y = 0; y < h; y++) {
            int a = 0, b = 0, c = 0, e = 0;
            for (int i = -r; i <= r; i++) {
                int p = px[y * w + Math.max(0, Math.min(w - 1, i))];
                a += p >>> 24;
                b += p >> 16 & 255;
                c += p >> 8 & 255;
                e += p & 255;
            }
            for (int x = 0; x < w; x++) {
                o[x * h + y] = a / n << 24 | b / n << 16 | c / n << 8 | e / n;
                int p = px[y * w + Math.min(w - 1, x + r + 1)], q = px[y * w + Math.max(0, x - r)];
                a += (p >>> 24) - (q >>> 24);
                b += (p >> 16 & 255) - (q >> 16 & 255);
                c += (p >> 8 & 255) - (q >> 8 & 255);
                e += (p & 255) - (q & 255);
            }
        }
        return o;
    }

    // ───────────────────────────────────────────── touch
    private boolean painting, pinching;
    private float lastX, lastY, downX, downY, d0, z0, mx0, my0, px0, py0;
    private long downAt;
    private Path outline;
    private Stroke live;

    private float ix(float x) {
        return (x - panX) / zoom;
    }

    private float iy(float y) {
        return (y - panY) / zoom;
    }

    private void maskLine(float ax, float ay, float bx, float by) {
        float k = mask.w / (float) base.getWidth(), r = Math.max(.8f, size * d / 2 / zoom * k), hard = mode == CUT ? 1 - soft : tool == REMOVE ? .92f : .5f;
        boolean add = tool == RESTORE || mode == RETOUCH;
        mask.line(ix(ax) * k, iy(ay) * k, ix(bx) * k, iy(by) * k, r, hard, add);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (busy) return true;
        float x = e.getX(), y = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                getParent().requestDisallowInterceptTouchEvent(true);
                downX = lastX = x;
                downY = lastY = y;
                downAt = System.currentTimeMillis();
                pinching = false;
                start(x, y);
                return true;
            case MotionEvent.ACTION_POINTER_DOWN:
                if (e.getPointerCount() == 2) {
                    if (painting) cancel();                      // it was the start of a pinch
                    pinching = true;
                    d0 = (float) Math.max(1, Math.hypot(e.getX(1) - e.getX(0), e.getY(1) - e.getY(0)));
                    z0 = zoom;
                    mx0 = (e.getX(0) + e.getX(1)) / 2;
                    my0 = (e.getY(0) + e.getY(1)) / 2;
                    px0 = panX;
                    py0 = panY;
                }
                return true;
            case MotionEvent.ACTION_MOVE:
                if (pinching && e.getPointerCount() >= 2) {
                    float s = (float) Math.hypot(e.getX(1) - e.getX(0), e.getY(1) - e.getY(0)) / d0, mx = (e.getX(0) + e.getX(1)) / 2, my = (e.getY(0) + e.getY(1)) / 2;
                    zoom = Math.max(whole() * .8f, Math.min(Math.max(whole() * 14, 6), z0 * s));
                    panX = mx - (mx0 - px0) / z0 * zoom;
                    panY = my - (my0 - py0) / z0 * zoom;
                    keep();
                    invalidate();
                } else if (painting) {
                    for (int i = 0; i < e.getHistorySize(); i++) move(e.getHistoricalX(i), e.getHistoricalY(i));
                    move(x, y);
                    if (mask != null && outline == null) sync();
                    invalidate();
                }
                return true;
            case MotionEvent.ACTION_UP:
                if (painting) finish(x, y);
                pinching = false;
                invalidate();
                performClick();
                return true;
            case MotionEvent.ACTION_CANCEL:
                if (painting) cancel();
                return true;
            default:
                return true;
        }
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }

    /** At least a good part of the picture stays on screen. */
    private void keep() {
        float w = base.getWidth() * zoom, h = base.getHeight() * zoom, a = Math.min(w, getWidth()) * .4f, b = Math.min(h, getHeight()) * .4f;
        panX = Math.max(a - w, Math.min(getWidth() - a, panX));
        panY = Math.max(b - h, Math.min(getHeight() - b, panY));
    }

    private void start(float x, float y) {
        painting = true;
        if (mode == DRAW) {
            live = new Stroke();
            live.tool = tool;
            live.color = color;
            live.size = size * d / zoom;
            live.ax = live.bx = ix(x);
            live.ay = live.by = iy(y);
            live.path.moveTo(live.ax, live.ay);
            live.path.lineTo(live.ax + .01f, live.ay);
        } else if (tool == CUT_OUTLINE || tool == KEEP_OUTLINE) {
            outline = new Path();
            outline.moveTo(x, y);
        } else if (tool != WAND) {
            was = mask.a.clone();
            mask.clean();
            if (mode == RETOUCH && tool != REMOVE) makeFx();
            maskLine(x, y, x, y);
            sync();
        }
        invalidate();
    }

    private void move(float x, float y) {
        if (Math.hypot(x - lastX, y - lastY) < 1.2f) return;
        if (live != null) {
            float ax = ix(lastX), ay = iy(lastY), bx = ix(x), by = iy(y);
            live.path.quadTo(ax, ay, (ax + bx) / 2, (ay + by) / 2);
            live.bx = bx;
            live.by = by;
        } else if (outline != null) outline.lineTo(x, y);
        else if (tool != WAND) maskLine(lastX, lastY, x, y);
        lastX = x;
        lastY = y;
    }

    private void cancel() {
        painting = false;
        live = null;
        outline = null;
        if (was != null) {
            System.arraycopy(was, 0, mask.a, 0, was.length);
            was = null;
            mask.clean();
            sync();
        }
        invalidate();
    }

    private void finish(float x, float y) {
        move(x, y);
        painting = false;
        if (mode == DRAW) {
            strokes.add(live);
            undone.clear();
            commit(live);
            live = null;
            changed.run();
        } else if (tool == WAND) {
            if (System.currentTimeMillis() - downAt < 700 && Math.hypot(x - downX, y - downY) < 16 * d) wand(x, y);
        } else if (outline != null) lasso();
        else {
            sync();
            if (mode == CUT) remember();
            else if (tool == REMOVE) remove();
            else bake();
        }
    }

    /** Keeps the state before the last stroke, only for the area it touched. */
    private void remember() {
        if (!mask.dirty()) return;
        Step s = new Step();
        s.l = mask.x0;
        s.t = mask.y0;
        s.r = mask.x1;
        s.b = mask.y1;
        Mask o = new Mask(mask.w, mask.h, was);
        s.mask = o.piece(s.l, s.t, s.r, s.b);
        push(s);
        was = null;
        mask.clean();
    }

    private void push(Step s) {
        undo.push(s);
        long n = 0;
        int k = 0;
        for (Step x : undo) {
            n += x.mask != null ? x.mask.length : x.pic.getByteCount();
            k++;
        }
        while (k > 1 && (n > 90_000_000 || k > 60)) {
            Step x = undo.removeLast();
            n -= x.mask != null ? x.mask.length : x.pic.getByteCount();
            k--;
        }
        changed.run();
    }

    boolean canUndo() {
        return !busy && (mode == DRAW ? !strokes.isEmpty() : !undo.isEmpty());
    }

    boolean canRedo() {
        return !undone.isEmpty();
    }

    boolean touched() {
        return mode == DRAW ? !strokes.isEmpty() : !undo.isEmpty();
    }

    void redo() {
        if (undone.isEmpty()) return;
        Stroke s = undone.remove(undone.size() - 1);
        strokes.add(s);
        commit(s);
        changed.run();
    }

    void undo() {
        if (!canUndo()) return;
        if (mode == DRAW) {
            undone.add(strokes.remove(strokes.size() - 1));
            ink.eraseColor(0);
            for (Stroke s : strokes) commit(s);
        } else {
            Step s = undo.pop();
            if (s.mask != null) {
                mask.put(s.mask, s.l, s.t, s.r, s.b);
                mask.clean();
                sync();
            } else {
                Canvas c = new Canvas(base);
                Paint p = new Paint();
                p.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC));
                c.drawBitmap(s.pic, s.l, s.t, p);
                fx = null;
            }
        }
        invalidate();
        changed.run();
    }

    // ───────────────────────────────────────────── cutting out
    private int[] small;

    private int[] pixels() {
        if (small == null) {
            Bitmap b = Bitmap.createScaledBitmap(base, mask.w, mask.h, true);
            small = new int[mask.w * mask.h];
            b.getPixels(small, 0, mask.w, 0, 0, mask.w, mask.h);
        }
        return small;
    }

    private void select(java.util.function.Supplier<byte[]> work, boolean add) {
        busy = true;
        changed.run();
        invalidate();
        new Thread(() -> {
            byte[] sel;
            try {
                sel = work.get();
            } catch (OutOfMemoryError e) {
                sel = null;
            }
            byte[] s = sel;
            main.post(() -> {
                busy = false;
                if (s != null) {
                    was = mask.a.clone();
                    mask.clean();
                    mask.apply(s, add);
                    sync();
                    remember();
                }
                changed.run();
                invalidate();
            });
        }, "select").start();
    }

    private void wand(float x, float y) {
        float k = mask.w / (float) base.getWidth();
        int sx = (int) (ix(x) * k), sy = (int) (iy(y) * k);
        if (sx < 0 || sy < 0 || sx >= mask.w || sy >= mask.h) return;
        Ui.tick(this);
        select(() -> {
            byte[] s = Mask.similar(pixels(), mask.w, mask.h, sx, sy, range);
            Mask.smooth(s, mask.w, mask.h);
            return s;
        }, false);
    }

    /** Removes a plain background: everything like the border and joined to it. */
    void plainBackground() {
        select(() -> {
            byte[] s = Mask.similar(pixels(), mask.w, mask.h, -1, -1, .28f);
            Mask.smooth(s, mask.w, mask.h);
            return s;
        }, false);
    }

    /** Takes over a finished cut-out: 0..1 for each point of a w x h picture. */
    void subject(java.nio.FloatBuffer f, int w, int h) {
        select(() -> {
            byte[] s = new byte[mask.w * mask.h];
            for (int y = 0; y < mask.h; y++) for (int x = 0; x < mask.w; x++) {
                float u = Math.max(0, Math.min(w - 1.001f, (x + .5f) * w / mask.w - .5f)), v = Math.max(0, Math.min(h - 1.001f, (y + .5f) * h / mask.h - .5f));
                int i = (int) u, j = (int) v, i1 = Math.min(w - 1, i + 1), j1 = Math.min(h - 1, j + 1);
                u -= i;
                v -= j;
                float q = (f.get(j * w + i) * (1 - u) + f.get(j * w + i1) * u) * (1 - v) + (f.get(j1 * w + i) * (1 - u) + f.get(j1 * w + i1) * u) * v;
                q = Math.max(0, Math.min(1, (q - .25f) / .5f));
                s[y * mask.w + x] = (byte) Math.round(255 * (1 - q));
            }
            return s;
        }, false);
    }

    private void lasso() {
        outline.close();
        Path p = new Path(outline);
        outline = null;
        Matrix back = new Matrix();
        float k = mask.w / (float) base.getWidth() / zoom;
        back.setTranslate(-panX, -panY);
        back.postScale(k, k);
        p.transform(back);
        boolean keep = tool == KEEP_OUTLINE;
        Bitmap b = Bitmap.createBitmap(mask.w, mask.h, Bitmap.Config.ALPHA_8);
        Canvas c = new Canvas(b);
        Paint q = new Paint(Paint.ANTI_ALIAS_FLAG);
        c.drawPath(p, q);
        byte[] s = new byte[mask.w * mask.h];
        read(b, s);
        if (keep) for (int i = 0; i < s.length; i++) s[i] = (byte) (255 - (s[i] & 255));
        was = mask.a.clone();
        mask.clean();
        mask.apply(s, false);
        sync();
        remember();
    }

    void invert() {
        was = mask.a.clone();
        for (int i = 0; i < mask.a.length; i++) mask.a[i] = (byte) (255 - (mask.a[i] & 255));
        whole(mask);
    }

    void reset() {
        was = mask.a.clone();
        java.util.Arrays.fill(mask.a, (byte) 255);
        whole(mask);
    }

    private void whole(Mask k) {
        k.x0 = k.y0 = 0;
        k.x1 = k.w;
        k.y1 = k.h;
        sync();
        remember();
    }

    /** Keeps only what the mask covers. Off screen, Android treats alpha-only pictures differently, so this uses a full one. */
    private void masked(Canvas c, RectF at) {
        int[] px = new int[mask.a.length];
        for (int i = 0; i < px.length; i++) px[i] = mask.a[i] << 24;
        Bitmap b = Bitmap.createBitmap(px, mask.w, mask.h, Bitmap.Config.ARGB_8888);
        c.drawBitmap(b, null, at, in);
        b.recycle();
    }

    /** The picture with everything outside the mask gone. */
    Bitmap cut() {
        Bitmap r = Bitmap.createBitmap(base.getWidth(), base.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(r);
        c.drawBitmap(base, 0, 0, null);
        masked(c, new RectF(0, 0, r.getWidth(), r.getHeight()));
        return r;
    }

    /** Edges of what's left, as fractions {x, y, w, h}, or null when nothing is. */
    float[] left() {
        int[] b = mask.bounds(8);
        if (b == null) return null;
        int pad = 2;
        float l = Math.max(0, b[0] - pad), t = Math.max(0, b[1] - pad), r = Math.min(mask.w, b[2] + pad), e = Math.min(mask.h, b[3] + pad);
        return new float[]{l / mask.w, t / mask.h, (r - l) / mask.w, (e - t) / mask.h};
    }

    // ───────────────────────────────────────────── retouching
    private int[] area(int pad) {
        float k = base.getWidth() / (float) mask.w;
        return new int[]{Math.max(0, (int) (mask.x0 * k) - pad), Math.max(0, (int) (mask.y0 * k) - pad), Math.min(base.getWidth(), (int) Math.ceil(mask.x1 * k) + pad), Math.min(base.getHeight(), (int) Math.ceil(mask.y1 * k) + pad)};
    }

    private void save(int[] a) {
        Step s = new Step();
        s.l = a[0];
        s.t = a[1];
        s.r = a[2];
        s.b = a[3];
        s.pic = Bitmap.createBitmap(base, a[0], a[1], a[2] - a[0], a[3] - a[1]).copy(Bitmap.Config.ARGB_8888, false);
        push(s);
    }

    private void emptyMask() {
        java.util.Arrays.fill(mask.a, (byte) 0);
        mask.clean();
        was = null;
        sync();
    }

    private void bake() {
        int[] a = area(2);
        if (a[2] > a[0] && a[3] > a[1]) {
            save(a);
            Canvas c = new Canvas(base);
            c.clipRect(a[0], a[1], a[2], a[3]);
            effect(c, new RectF(0, 0, base.getWidth(), base.getHeight()), false);
        }
        emptyMask();
    }

    private void remove() {
        int[] hole = area(3);
        int hw = hole[2] - hole[0], hh = hole[3] - hole[1];
        if (hw <= 0 || hh <= 0) {
            emptyMask();
            return;
        }
        int pad = Math.max(56, (int) (Math.max(hw, hh) * .95));
        int l = Math.max(0, hole[0] - pad), t = Math.max(0, hole[1] - pad), w = Math.min(base.getWidth(), hole[2] + pad) - l, h = Math.min(base.getHeight(), hole[3] + pad) - t;
        busy = true;
        changed.run();
        new Thread(() -> {
            int[] px = null;
            String bad = null;
            try {
                int[] q = new int[w * h];
                base.getPixels(q, 0, w, l, t, w, h);
                boolean[] mark = new boolean[w * h];
                float k = mask.w / (float) base.getWidth();
                for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
                    int mx = Math.min(mask.w - 1, (int) ((x + l + .5f) * k)), my = Math.min(mask.h - 1, (int) ((y + t + .5f) * k));
                    mark[y * w + x] = (mask.a[my * mask.w + mx] & 255) > 24;
                }
                if (Heal.fill(q, w, h, mark, () -> false)) px = q;
                else bad = "There's too little left around it to fill the gap. Mark a smaller part.";
            } catch (OutOfMemoryError e) {
                bad = "The phone ran out of memory. Mark a smaller part.";
            }
            int[] r = px;
            String b = bad;
            main.post(() -> {
                busy = false;
                if (r != null) {
                    save(hole);
                    base.setPixels(r, (hole[1] - t) * w + hole[0] - l, w, hole[0], hole[1], hw, hh);
                    fx = null;
                } else trouble.accept(b);
                emptyMask();
                changed.run();
            });
        }, "remove").start();
        invalidate();
    }

    // ───────────────────────────────────────────── drawing
    private void commit(Stroke s) {
        Canvas c = new Canvas(ink);
        c.scale(ink.getWidth() / (float) base.getWidth(), ink.getHeight() / (float) base.getHeight());
        paint(c, s);
        invalidate();
    }

    private static void paint(Canvas c, Stroke s) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(s.size);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setColor(s.color);
        Path q = s.path;
        switch (s.tool) {
            case MARKER:
                p.setStrokeCap(Paint.Cap.SQUARE);
                p.setStrokeWidth(s.size * 2.4f);
                p.setAlpha(110);
                break;
            case NEON:
                p.setMaskFilter(new BlurMaskFilter(s.size * 1.5f, BlurMaskFilter.Blur.NORMAL));
                p.setStrokeWidth(s.size * 1.7f);
                c.drawPath(q, p);
                p.setMaskFilter(null);
                p.setStrokeWidth(s.size * .75f);
                p.setColor(Color.rgb((Color.red(s.color) + 255 * 3) / 4, (Color.green(s.color) + 255 * 3) / 4, (Color.blue(s.color) + 255 * 3) / 4));
                break;
            case DASHES:
                p.setPathEffect(new DashPathEffect(new float[]{s.size * 2.6f, s.size * 2.4f}, 0));
                break;
            case RUB:
                p.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
                p.setStrokeWidth(s.size * 1.6f);
                break;
            case LINE:
            case ARROW: {
                q = new Path();
                q.moveTo(s.ax, s.ay);
                q.lineTo(s.bx, s.by);
                if (s.tool == ARROW) {
                    double a = Math.atan2(s.by - s.ay, s.bx - s.ax);
                    float len = Math.min(s.size * 5, (float) Math.hypot(s.bx - s.ax, s.by - s.ay) * .6f);
                    for (int i = -1; i <= 1; i += 2) {
                        q.moveTo(s.bx, s.by);
                        q.lineTo((float) (s.bx - len * Math.cos(a + i * .55)), (float) (s.by - len * Math.sin(a + i * .55)));
                    }
                }
                break;
            }
            case BOX:
            case CIRCLE: {
                q = new Path();
                RectF r = new RectF(Math.min(s.ax, s.bx), Math.min(s.ay, s.by), Math.max(s.ax, s.bx), Math.max(s.ay, s.by));
                if (s.tool == BOX) q.addRoundRect(r, s.size * .6f, s.size * .6f, Path.Direction.CW);
                else q.addOval(r, Path.Direction.CW);
                break;
            }
            default:
        }
        c.drawPath(q, p);
    }

    Bitmap ink() {
        return ink;
    }

    /** Edges of the drawing, as fractions {x, y, w, h}, or null when it's empty. */
    float[] inked() {
        int w = ink.getWidth(), h = ink.getHeight(), l = w, t = h, r = 0, b = 0;
        int[] row = new int[w];
        for (int y = 0; y < h; y++) {
            ink.getPixels(row, 0, w, 0, y, w, 1);
            for (int x = 0; x < w; x++) if (row[x] >>> 24 > 3) {
                l = Math.min(l, x);
                r = Math.max(r, x + 1);
                t = Math.min(t, y);
                b = y + 1;
            }
        }
        return r > l ? new float[]{l / (float) w, t / (float) h, (r - l) / (float) w, (b - t) / (float) h} : null;
    }
}
