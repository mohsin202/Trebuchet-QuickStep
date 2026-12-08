package com.android.launcher3.desktop;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.provider.ContactsContract;
import android.provider.Settings;
import android.widget.Toast;

import com.android.launcher3.allapps.AllAppsGridAdapter.AdapterItem;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** Builds the list-style search results (Settings, Contacts, Files, Web). */
public final class DesktopSearch {

    private DesktopSearch() { }

    private static final String[][] SETTINGS = {
            {"Wi-Fi", Settings.ACTION_WIFI_SETTINGS},
            {"Bluetooth", Settings.ACTION_BLUETOOTH_SETTINGS},
            {"Network & internet", Settings.ACTION_WIRELESS_SETTINGS},
            {"Airplane mode", Settings.ACTION_AIRPLANE_MODE_SETTINGS},
            {"Mobile data & roaming", Settings.ACTION_DATA_ROAMING_SETTINGS},
            {"Hotspot & tethering", "android.settings.TETHER_SETTINGS"},
            {"VPN", "android.net.vpn.SETTINGS"},
            {"Display", Settings.ACTION_DISPLAY_SETTINGS},
            {"Sound", Settings.ACTION_SOUND_SETTINGS},
            {"Notifications", "android.settings.NOTIFICATION_SETTINGS"},
            {"Battery", Settings.ACTION_BATTERY_SAVER_SETTINGS},
            {"Storage", Settings.ACTION_INTERNAL_STORAGE_SETTINGS},
            {"Apps", Settings.ACTION_APPLICATION_SETTINGS},
            {"Default apps", Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS},
            {"Location", Settings.ACTION_LOCATION_SOURCE_SETTINGS},
            {"Security", Settings.ACTION_SECURITY_SETTINGS},
            {"Privacy", Settings.ACTION_PRIVACY_SETTINGS},
            {"Accessibility", Settings.ACTION_ACCESSIBILITY_SETTINGS},
            {"Date & time", Settings.ACTION_DATE_SETTINGS},
            {"Language & input", Settings.ACTION_LOCALE_SETTINGS},
            {"Keyboard", Settings.ACTION_INPUT_METHOD_SETTINGS},
            {"NFC", Settings.ACTION_NFC_SETTINGS},
            {"Cast", Settings.ACTION_CAST_SETTINGS},
            {"Developer options", Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS},
            {"About phone", Settings.ACTION_DEVICE_INFO_SETTINGS},
            {"Accounts", Settings.ACTION_SYNC_SETTINGS},
            {"Wallpaper", Intent.ACTION_SET_WALLPAPER},
            {"System settings", Settings.ACTION_SETTINGS},
    };

    private static void start(Context c, Intent i) {
        try {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(i);
        } catch (Exception e) {
            Toast.makeText(c, "Cannot open", Toast.LENGTH_SHORT).show();
        }
    }

    private static Bitmap letter(String text, int color) {
        int s = 96;
        Bitmap b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(color);
        cv.drawCircle(s / 2f, s / 2f, s / 2f, p);
        p.setColor(0xFFFFFFFF);
        p.setTextSize(48);
        p.setTextAlign(Paint.Align.CENTER);
        cv.drawText(text, s / 2f, s / 2f + 17, p);
        return b;
    }

    private static Bitmap toBitmap(Drawable d) {
        int s = 96;
        Bitmap b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(b);
        d.setBounds(0, 0, s, s);
        d.draw(cv);
        return b;
    }

    public static List<AdapterItem> build(Context c, String query, boolean withFiles) {
        String q = query.trim();
        String ql = q.toLowerCase();
        List<AdapterItem> out = new ArrayList<>();
        if (q.isEmpty()) return out;

        // Settings
        Bitmap gear = null;
        List<AdapterItem> set = new ArrayList<>();
        for (String[] s : SETTINGS) {
            if (!s[0].toLowerCase().contains(ql)) continue;
            if (gear == null) {
                try {
                    gear = toBitmap(c.getPackageManager().getApplicationIcon("com.android.settings"));
                } catch (Exception e) {
                    gear = letter("S", 0xFF607D8B);
                }
            }
            final String action = s[1];
            set.add(AdapterItem.asRow(0, s[0], "System settings", gear, null,
                    () -> start(c, new Intent(action))));
            if (set.size() >= 6) break;
        }
        if (!set.isEmpty()) {
            out.add(AdapterItem.asHeader(0, "Settings"));
            out.addAll(set);
        }

        // Contacts
        if (c.checkSelfPermission(Manifest.permission.READ_CONTACTS)
                == PackageManager.PERMISSION_GRANTED) {
            List<AdapterItem> cs = new ArrayList<>();
            try (Cursor cur = c.getContentResolver().query(ContactsContract.Contacts.CONTENT_URI,
                    new String[] {ContactsContract.Contacts._ID,
                            ContactsContract.Contacts.LOOKUP_KEY,
                            ContactsContract.Contacts.DISPLAY_NAME_PRIMARY},
                    ContactsContract.Contacts.DISPLAY_NAME_PRIMARY + " LIKE ?",
                    new String[] {"%" + q + "%"},
                    ContactsContract.Contacts.DISPLAY_NAME_PRIMARY + " ASC")) {
                while (cur != null && cur.moveToNext() && cs.size() < 6) {
                    String name = cur.getString(2) == null ? "Contact" : cur.getString(2);
                    final Uri uri = ContactsContract.Contacts.getLookupUri(
                            cur.getLong(0), cur.getString(1));
                    cs.add(AdapterItem.asRow(0, name, "Contact",
                            letter(name.isEmpty() ? "?" : name.substring(0, 1).toUpperCase(),
                                    0xFF43A047), null,
                            () -> start(c, new Intent(Intent.ACTION_VIEW, uri))));
                }
            } catch (Exception ignored) { }
            if (!cs.isEmpty()) {
                out.add(AdapterItem.asHeader(0, "Contacts"));
                out.addAll(cs);
            }
        }

        // Files (folders first)
        List<File> files = withFiles ? DesktopFiles.search(c, q, 40) : new ArrayList<File>();
        if (!files.isEmpty()) {
            List<File> dirs = new ArrayList<>(), plain = new ArrayList<>();
            for (File f : files) (f.isDirectory() ? dirs : plain).add(f);
            List<File> shown = new ArrayList<>();
            shown.addAll(dirs.subList(0, Math.min(dirs.size(), 6)));
            shown.addAll(plain.subList(0, Math.min(plain.size(), 14)));
            out.add(AdapterItem.asHeader(0, "Files"));
            for (File f : shown) {
                out.add(AdapterItem.asRow(0, DesktopFiles.displayName(f),
                        f.getParent() == null ? "" : f.getParent(),
                        DesktopFiles.thumb(c, f), f, () -> DesktopFiles.open(c, f)));
            }
        }

        // Web
        out.add(AdapterItem.asHeader(0, "Web"));
        out.add(AdapterItem.asRow(0, "Search the web for “" + q + "”", "",
                letter("W", 0xFF1E88E5), null, () -> {
                    Intent i = new Intent(Intent.ACTION_WEB_SEARCH)
                            .putExtra(android.app.SearchManager.QUERY, q);
                    try {
                        start(c, i);
                    } catch (Exception e) {
                        start(c, new Intent(Intent.ACTION_VIEW,
                                Uri.parse("https://www.google.com/search?q=" + Uri.encode(q))));
                    }
                }));
        return out;
    }
}
