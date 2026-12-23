package com.ytdlpstudio;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.graphics.drawable.AnimatedImageDrawable;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.widget.ImageView;

import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Shows a sticker, moving if it moves (a still picture before Android 9). */
final class StickerView extends ImageView {
    private static final ExecutorService LOAD = Executors.newFixedThreadPool(2);
    private File file;
    private int side;

    StickerView(Context c) {
        super(c);
        setScaleType(ScaleType.FIT_CENTER);
    }

    /** side = about how many pixels wide it's shown. */
    void show(File f, int side) {
        if (f.equals(file) && getDrawable() != null) return;
        file = f;
        this.side = side;
        setImageDrawable(null);
        load();
    }

    private void load() {
        File f = file;
        int px = Math.min(Stickers.SIDE, side);
        LOAD.execute(() -> {
            Drawable d = null;
            if (f != file) return;
            if (Build.VERSION.SDK_INT >= 28) try {
                d = ImageDecoder.decodeDrawable(ImageDecoder.createSource(f), (dec, info, src) -> dec.setTargetSize(px, px));
            } catch (Exception | Error e) {
                // fall through to the first picture
            }
            if (d == null) {
                Bitmap b = Stickers.first(f);
                if (b != null) d = new BitmapDrawable(getResources(), b);
            }
            Drawable r = d;
            post(() -> {
                if (f != file || r == null) return;
                setImageDrawable(r);
                play(true);
            });
        });
    }

    private void play(boolean on) {
        Drawable d = getDrawable();
        if (Build.VERSION.SDK_INT < 28 || !(d instanceof AnimatedImageDrawable)) return;
        AnimatedImageDrawable a = (AnimatedImageDrawable) d;
        if (on) {
            a.setRepeatCount(AnimatedImageDrawable.REPEAT_INFINITE);
            a.start();
        } else a.stop();
    }

    @Override
    protected void onVisibilityChanged(android.view.View v, int how) {
        super.onVisibilityChanged(v, how);
        play(how == VISIBLE && isShown());
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        play(false);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        play(true);
    }
}
