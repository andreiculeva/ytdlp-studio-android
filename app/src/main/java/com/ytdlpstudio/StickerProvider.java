package com.ytdlpstudio;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileNotFoundException;
import java.util.Collections;
import java.util.List;

/** How WhatsApp reads the packs. The addresses and column names are fixed by WhatsApp; only it may read (see the manifest). */
public final class StickerProvider extends ContentProvider {
    static final String AUTHORITY = "com.ytdlpstudio.stickers";

    static void changed(Context c, String id) {
        c.getContentResolver().notifyChange(Uri.parse("content://" + AUTHORITY + "/metadata/" + id), null);
        c.getContentResolver().notifyChange(Uri.parse("content://" + AUTHORITY + "/stickers/" + id), null);
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Cursor query(Uri u, String[] what, String where, String[] args, String order) {
        List<String> s = u.getPathSegments();
        if (!s.isEmpty() && s.get(0).equals("metadata") && s.size() <= 2) {
            MatrixCursor m = new MatrixCursor(new String[]{"sticker_pack_identifier", "sticker_pack_name", "sticker_pack_publisher", "sticker_pack_icon", "android_play_store_link", "ios_app_download_link",
                    "sticker_pack_publisher_email", "sticker_pack_publisher_website", "sticker_pack_privacy_policy_website", "sticker_pack_license_agreement_website", "image_data_version",
                    "whatsapp_will_not_cache_stickers", "animated_sticker_pack"});
            Stickers.Pack one = s.size() == 2 ? Stickers.load(getContext(), s.get(1)) : null;
            for (Stickers.Pack p : s.size() == 1 ? Stickers.list(getContext()) : one == null ? Collections.<Stickers.Pack>emptyList() : Collections.singletonList(one))
                m.addRow(new Object[]{p.id, cut(p.name), cut(p.author), Stickers.tray(p), "", "", "", "", "", "", String.valueOf(p.version), 0, p.moves() ? 1 : 0});
            m.setNotificationUri(getContext().getContentResolver(), u);
            return m;
        }
        if (s.size() == 2 && s.get(0).equals("stickers")) {
            MatrixCursor m = new MatrixCursor(new String[]{"sticker_file_name", "sticker_emoji", "sticker_accessibility_text", "sticker_sound_file_name"});
            Stickers.Pack p = Stickers.load(getContext(), s.get(1));
            if (p != null) for (Stickers.Sticker k : p.stickers) {
                int most = p.moves() ? 255 : 125;
                m.addRow(new Object[]{Stickers.shipped(p, k), android.text.TextUtils.join(",", k.emoji), k.text.length() > most ? k.text.substring(0, most) : k.text, k.sound.isEmpty() ? null : k.sound});
            }
            m.setNotificationUri(getContext().getContentResolver(), u);
            return m;
        }
        throw new IllegalArgumentException("Unknown address " + u);
    }

    private static String cut(String s) {
        return s.length() > 128 ? s.substring(0, 128) : s;
    }

    /** The file behind an address, only if it really belongs to the pack. */
    private File find(Uri u) {
        List<String> s = u.getPathSegments();
        if (s.size() != 3 || !s.get(0).equals("stickers_asset")) return null;
        Stickers.Pack p = Stickers.load(getContext(), s.get(1));
        if (p == null) return null;
        String n = s.get(2);
        boolean ours = n.matches("tray_[0-9]+\\.png");
        for (Stickers.Sticker k : p.stickers) ours |= n.equals(k.file) || n.equals("m_" + k.file) || !k.sound.isEmpty() && n.equals(k.sound);
        if (!ours) return null;
        File f = new File(Stickers.dir(getContext(), p.id), n.startsWith("tray_") ? Stickers.tray(p) : n);
        return f.isFile() ? f : null;
    }

    @Override
    public AssetFileDescriptor openAssetFile(Uri u, String mode) throws FileNotFoundException {
        File f = find(u);
        if (f == null || !mode.equals("r")) throw new FileNotFoundException(String.valueOf(u));
        return new AssetFileDescriptor(ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY), 0, f.length());
    }

    @Override
    public ParcelFileDescriptor openFile(Uri u, String mode) throws FileNotFoundException {
        return openAssetFile(u, mode).getParcelFileDescriptor();
    }

    @Override
    public String getType(Uri u) {
        String n = String.valueOf(u.getLastPathSegment());
        return n.endsWith(".webp") ? "image/webp" : n.endsWith(".png") ? "image/png" : n.endsWith(".opus") ? "audio/ogg"
                : (u.getPathSegments().size() == 2 && u.getPathSegments().get(0).equals("metadata") ? "vnd.android.cursor.item/vnd." : "vnd.android.cursor.dir/vnd.") + AUTHORITY + "." + (u.getPathSegments().isEmpty() ? "" : u.getPathSegments().get(0));
    }

    @Override
    public Uri insert(Uri u, ContentValues v) {
        throw new UnsupportedOperationException();
    }

    @Override
    public int delete(Uri u, String s, String[] a) {
        throw new UnsupportedOperationException();
    }

    @Override
    public int update(Uri u, ContentValues v, String s, String[] a) {
        throw new UnsupportedOperationException();
    }
}
