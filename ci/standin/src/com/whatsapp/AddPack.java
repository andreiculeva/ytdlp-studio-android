package com.whatsapp;

import android.app.Activity;
import android.content.Intent;
import android.content.res.AssetFileDescriptor;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;

import java.io.InputStream;

/** Reads a pack through its provider and says yes, or no with a reason. */
public final class AddPack extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        String id = getIntent().getStringExtra("sticker_pack_id"), au = getIntent().getStringExtra("sticker_pack_authority"), name = getIntent().getStringExtra("sticker_pack_name");
        try {
            Uri root = Uri.parse("content://" + au);
            int n = 0, loud = 0;
            try (Cursor c = getContentResolver().query(root.buildUpon().appendPath("metadata").appendPath(id).build(), null, null, null, null)) {
                if (c == null || !c.moveToFirst()) throw new IllegalStateException("no such pack");
                if (!name.equals(text(c, "sticker_pack_name"))) throw new IllegalStateException("the name differs");
                if (text(c, "sticker_pack_publisher").isEmpty() || text(c, "image_data_version").isEmpty()) throw new IllegalStateException("something is empty");
                if (size(root, id, text(c, "sticker_pack_icon")) > 50 * 1024) throw new IllegalStateException("tray icon too big");
                Log.i("StandIn", "moving " + c.getInt(c.getColumnIndexOrThrow("animated_sticker_pack")));
            }
            try (Cursor c = getContentResolver().query(root.buildUpon().appendPath("stickers").appendPath(id).build(), null, null, null, null)) {
                while (c.moveToNext()) {
                    n++;
                    if (text(c, "sticker_emoji").isEmpty()) throw new IllegalStateException("no emoji");
                    if (size(root, id, text(c, "sticker_file_name")) > 500 * 1024) throw new IllegalStateException("sticker too big");
                    String s = c.getString(c.getColumnIndexOrThrow("sticker_sound_file_name"));
                    if (s != null) {
                        loud++;
                        if (size(root, id, s) > 256 * 1024) throw new IllegalStateException("sound too big");
                    }
                }
            }
            if (n < 3 || n > 30) throw new IllegalStateException("3 to 30 stickers, not " + n);
            getSharedPreferences("packs", MODE_PRIVATE).edit().putBoolean(id, true).commit();
            Log.i("StandIn", "added " + n + " stickers, " + loud + " with sound");
            setResult(RESULT_OK);
        } catch (Exception e) {
            Log.i("StandIn", "refused: " + e);
            setResult(RESULT_CANCELED, new Intent().putExtra("validation_error", String.valueOf(e.getMessage())));
        }
        finish();
    }

    private static String text(Cursor c, String k) {
        String s = c.getString(c.getColumnIndexOrThrow(k));
        return s == null ? "" : s;
    }

    private long size(Uri root, String id, String file) throws Exception {
        long n = 0;
        try (AssetFileDescriptor f = getContentResolver().openAssetFileDescriptor(root.buildUpon().appendPath("stickers_asset").appendPath(id).appendPath(file).build(), "r"); InputStream in = f.createInputStream()) {
            byte[] b = new byte[65536];
            int k;
            while ((k = in.read(b)) > 0) n += k;
        }
        if (n == 0) throw new IllegalStateException(file + " is empty");
        return n;
    }
}
