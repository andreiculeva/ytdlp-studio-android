package com.ytdlpstudio;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;

import java.util.ArrayList;
import java.util.List;

/** Everything that talks to WhatsApp: is it there, does it have a pack, please add this one. */
final class WhatsApp {
    static final String NORMAL = "com.whatsapp", BUSINESS = "com.whatsapp.w4b";
    /** The first version that plays stickers with sound. */
    static final String SOUND_FROM = "2.26.48.10";

    private WhatsApp() {
    }

    static List<String> installed(Context c) {
        List<String> l = new ArrayList<>();
        for (String p : new String[]{NORMAL, BUSINESS}) try {
            if (c.getPackageManager().getApplicationInfo(p, 0).enabled) l.add(p);
        } catch (PackageManager.NameNotFoundException ignored) {
            // not on this phone
        }
        return l;
    }

    static String name(String app) {
        return app.equals(BUSINESS) ? "WhatsApp Business" : "WhatsApp";
    }

    static String version(Context c, String app) {
        try {
            String v = c.getPackageManager().getPackageInfo(app, 0).versionName;
            return v == null ? "" : v;
        } catch (PackageManager.NameNotFoundException e) {
            return "";
        }
    }

    /** Compares versions like 2.26.48.10 number by number. */
    static boolean atLeast(String v, String want) {
        String[] a = v.split("[^0-9]+"), b = want.split("\\.");
        for (int i = 0; i < b.length; i++) {
            int x = i < a.length && !a[i].isEmpty() && a[i].length() < 9 ? Integer.parseInt(a[i]) : 0, y = Integer.parseInt(b[i]);
            if (x != y) return x > y;
        }
        return true;
    }

    /** Whether this app already has the pack. */
    static boolean has(Context c, String app, String pack) {
        Uri u = new Uri.Builder().scheme("content").authority(app + ".provider.sticker_whitelist_check").appendPath("is_whitelisted")
                .appendQueryParameter("authority", StickerProvider.AUTHORITY).appendQueryParameter("identifier", pack).build();
        try (Cursor q = c.getContentResolver().query(u, null, null, null, null)) {
            return q != null && q.moveToFirst() && q.getInt(q.getColumnIndexOrThrow("result")) == 1;
        } catch (RuntimeException e) {
            return false;                                       // an old version, or it doesn't answer
        }
    }

    /** In at least one WhatsApp. */
    static boolean has(Context c, String pack) {
        for (String app : installed(c)) if (has(c, app, pack)) return true;
        return false;
    }

    /** Asks WhatsApp to add the pack; it shows its own question. The answer arrives in onActivityResult. */
    static void add(Activity a, Stickers.Pack p, int req, String app) {
        Intent i = new Intent("com.whatsapp.intent.action.ENABLE_STICKER_PACK").setPackage(app)
                .putExtra("sticker_pack_id", p.id).putExtra("sticker_pack_authority", StickerProvider.AUTHORITY).putExtra("sticker_pack_name", p.name);
        try {
            a.startActivityForResult(i, req);
        } catch (ActivityNotFoundException | SecurityException e) {
            Snack.show(a, name(app) + " is too old for sticker packs. Update it and try again.");
        }
    }
}
