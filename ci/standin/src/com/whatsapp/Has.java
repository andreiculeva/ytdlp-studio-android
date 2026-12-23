package com.whatsapp;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;

/** Tells an app whether one of its packs was added. */
public final class Has extends ContentProvider {
    public boolean onCreate() {
        return true;
    }

    public Cursor query(Uri u, String[] a, String b, String[] c, String d) {
        MatrixCursor m = new MatrixCursor(new String[]{"result"});
        m.addRow(new Object[]{getContext().getSharedPreferences("packs", Context.MODE_PRIVATE).getBoolean(u.getQueryParameter("identifier"), false) ? 1 : 0});
        return m;
    }

    public String getType(Uri u) {
        return null;
    }

    public Uri insert(Uri u, ContentValues v) {
        return null;
    }

    public int delete(Uri u, String s, String[] a) {
        return 0;
    }

    public int update(Uri u, ContentValues v, String s, String[] a) {
        return 0;
    }
}
