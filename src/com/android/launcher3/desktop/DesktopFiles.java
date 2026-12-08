package com.android.launcher3.desktop;

import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.util.Pair;
import android.view.View;
import android.webkit.MimeTypeMap;
import android.widget.EditText;
import android.widget.Toast;

import com.android.launcher3.LauncherAppState;
import com.android.launcher3.LauncherSettings;
import com.android.launcher3.Launcher;
import com.android.launcher3.R;
import com.android.launcher3.icons.BitmapInfo;
import com.android.launcher3.model.AllAppsList;
import com.android.launcher3.model.BaseModelUpdateTask;
import com.android.launcher3.model.BgDataModel;
import com.android.launcher3.model.data.ItemInfo;
import com.android.launcher3.model.data.WorkspaceItemInfo;
import com.android.launcher3.popup.SystemShortcut;
import com.android.launcher3.views.OptionsPopupView;
import com.android.launcher3.views.OptionsPopupView.OptionItem;
import com.android.launcher3.logging.StatsLogManager;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Desktop files support: files/folders that live in the Desktop directory and appear on Home.
 */
public final class DesktopFiles {

    public static final String EXTRA_PATH = "dl_path";
    public static final String AUTHORITY = "com.android.launcher3.files";
    public static final String ACTION_ITEM = "com.android.launcher3.DESKTOP_ITEM";
    public static final String LINK_EXT = "desktoplink";
    private static final int S = 192;

    private static File sClip;
    private static boolean sClipCut;
    private static RectF sLastTarget = new RectF();

    private DesktopFiles() { }

    // ---------------------------------------------------------------- paths

    public static File root(Context c) {
        try {
            File d = new File(Environment.getExternalStorageDirectory(), "Desktop");
            if ((d.isDirectory() || d.mkdirs()) && d.canWrite()) return d;
        } catch (Exception ignored) { }
        File d = c.getExternalFilesDir("Desktop");
        if (d == null) d = new File(c.getFilesDir(), "Desktop");
        d.mkdirs();
        return d;
    }

    public static File unique(File dir, String name) {
        File f = new File(dir, name);
        if (!f.exists()) return f;
        String base = name, ext = "";
        int dot = name.lastIndexOf('.');
        if (dot > 0) { base = name.substring(0, dot); ext = name.substring(dot); }
        for (int i = 2; i < 10000; i++) {
            f = new File(dir, base + " (" + i + ")" + ext);
            if (!f.exists()) return f;
        }
        return f;
    }

    public static boolean isLink(File f) {
        return f.isFile() && f.getName().toLowerCase().endsWith("." + LINK_EXT);
    }

    public static File linkTarget(File f) {
        try (java.io.BufferedReader r = new java.io.BufferedReader(
                new java.io.FileReader(f))) {
            r.readLine();
            String p = r.readLine();
            if (p != null && !p.trim().isEmpty()) return new File(p.trim());
        } catch (Exception ignored) { }
        return null;
    }

    public static String displayName(File f) {
        String n = f.getName();
        if (isLink(f)) n = n.substring(0, n.length() - LINK_EXT.length() - 1);
        return n;
    }

    public static File[] list(File dir) {
        File[] a = dir.listFiles();
        if (a == null) return new File[0];
        List<File> out = new ArrayList<>();
        for (File f : a) if (!f.getName().startsWith(".")) out.add(f);
        File[] r = out.toArray(new File[0]);
        Arrays.sort(r, (x, y) -> {
            if (x.isDirectory() != y.isDirectory()) return x.isDirectory() ? -1 : 1;
            return x.getName().compareToIgnoreCase(y.getName());
        });
        return r;
    }

    // ---------------------------------------------------------------- operations

    public static File create(File dir, String name, boolean folder) {
        File f = unique(dir, name);
        try {
            if (folder) { if (!f.mkdirs()) return null; }
            else if (!f.createNewFile()) return null;
            return f;
        } catch (Exception e) {
            return null;
        }
    }

    public static void delete(File f) {
        File[] kids = f.isDirectory() ? f.listFiles() : null;
        if (kids != null) for (File k : kids) delete(k);
        f.delete();
    }

    private static boolean copy(File from, File to) {
        try {
            if (from.isDirectory()) {
                if (!to.mkdirs() && !to.isDirectory()) return false;
                File[] kids = from.listFiles();
                if (kids != null) for (File k : kids) copy(k, new File(to, k.getName()));
                return true;
            }
            try (InputStream in = new FileInputStream(from);
                 OutputStream out = new FileOutputStream(to)) {
                byte[] b = new byte[64 * 1024];
                int n;
                while ((n = in.read(b)) > 0) out.write(b, 0, n);
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public static boolean hasClip() { return sClip != null && sClip.exists(); }

    public static void setClip(File f, boolean cut) { sClip = f; sClipCut = cut; }

    public static boolean paste(File dir) {
        if (!hasClip()) return false;
        if (sClip.isDirectory() && dir.getAbsolutePath()
                .startsWith(sClip.getAbsolutePath() + File.separator)) return false;
        File dst = unique(dir, sClip.getName());
        boolean ok;
        if (sClipCut) {
            ok = sClip.renameTo(dst);
            if (!ok) { ok = copy(sClip, dst); if (ok) delete(sClip); }
            sClip = null;
        } else {
            ok = copy(sClip, dst);
        }
        return ok;
    }

    public static boolean rename(File f, String name) {
        File dst = new File(f.getParentFile(), name);
        if (dst.exists()) return false;
        return f.renameTo(dst);
    }

    // ---------------------------------------------------------------- opening

    public static Uri uriFor(File f) {
        return new Uri.Builder().scheme("content").authority(AUTHORITY)
                .appendPath(f.getAbsolutePath().replace("/", "∕")).build();
    }

    public static File fileFromUri(Uri u) {
        String seg = u.getLastPathSegment();
        if (seg == null) return null;
        return new File(seg.replace("∕", "/"));
    }

    public static String mimeOf(File f) {
        String n = f.getName();
        int dot = n.lastIndexOf('.');
        String m = dot > 0 ? MimeTypeMap.getSingleton()
                .getMimeTypeFromExtension(n.substring(dot + 1).toLowerCase()) : null;
        if (m == null && dot > 0) {
            switch (n.substring(dot + 1).toLowerCase()) {
                case "apk": case "apks": case "xapk":
                    m = "application/vnd.android.package-archive"; break;
                case "txt": case "log": case "md": case "json": case "xml": case "csv":
                    m = "text/plain"; break;
                default: break;
            }
        }
        return m != null ? m : "*/*";
    }

    public static boolean isImage(File f) { return mimeOf(f).startsWith("image/"); }
    public static boolean isVideo(File f) { return mimeOf(f).startsWith("video/"); }

    /** MediaStore uri of a media file (players/galleries handle these best), or null. */
    public static Uri mediaUri(Context c, File f) {
        String m = mimeOf(f);
        Uri base;
        if (m.startsWith("video/")) base = android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI;
        else if (m.startsWith("image/")) base = android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
        else if (m.startsWith("audio/")) base = android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
        else return null;
        try (android.database.Cursor q = c.getContentResolver().query(base,
                new String[] {android.provider.MediaStore.MediaColumns._ID},
                android.provider.MediaStore.MediaColumns.DATA + "=?",
                new String[] {f.getAbsolutePath()}, null)) {
            if (q != null && q.moveToFirst()) {
                return android.content.ContentUris.withAppendedId(base, q.getLong(0));
            }
        } catch (Exception ignored) { }
        return null;
    }

    /**
     * Folder: open in an installed Desktop Files app if there is one, otherwise in the system
     * DocumentsUI; our own simple browser is only the last fallback.
     */
    public static Intent folderIntent(Context c, File dir) {
        // reliable: the launcher's own folder window (same icons, same file operations)
        Intent i = new Intent();
        i.setClassName(c.getPackageName(), DesktopFolderActivity.class.getName());
        i.putExtra(DesktopFolderActivity.EXTRA_DIR, dir.getAbsolutePath());
        return i;
    }

    /** Asks which app should show the folder: a bottom sheet like Android's "Open with". */
    public static void chooseFolderApp(final Context c, final File dir, boolean withOwn) {
        pickFolderApp(c, dir, withOwn, true);
    }

    /**
     * Opens the folder straight away: Desktop Files if it is installed, otherwise DocumentsUI,
     * otherwise the launcher's own folder window. No question is asked.
     */
    public static void openFolderAuto(final Context c, final File dir) {
        pickFolderApp(c, dir, true, false);
    }

    private static void pickFolderApp(final Context c, final File dir, boolean withOwn,
            boolean ask) {
        final PackageManager pm = c.getPackageManager();
        final List<Intent> intents = new ArrayList<>();
        final List<CharSequence> labels = new ArrayList<>();
        final List<android.graphics.drawable.Drawable> icons = new ArrayList<>();
        try {
            // Desktop Files: its own action with the folder path (the plain VIEW intent would
            // send it to the "connected phone" screen instead)
            Intent open = new Intent("com.android.desktopfiles.OPEN")
                    .setPackage("com.android.desktopfiles")
                    .putExtra("path", dir.getAbsolutePath())
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NEW_DOCUMENT
                            | Intent.FLAG_ACTIVITY_MULTIPLE_TASK);
            android.content.pm.ResolveInfo r = pm.resolveActivity(open, 0);
            if (r != null) {
                intents.add(open);
                labels.add(r.loadLabel(pm));
                icons.add(r.loadIcon(pm));
            }
        } catch (Throwable ignored) { }
        try {
            Set<String> seen = new HashSet<>();
            seen.add("com.android.desktopfiles");
            seen.add(c.getPackageName());
            for (Intent v : folderVariants(c, dir)) {
                for (android.content.pm.ResolveInfo r : pm.queryIntentActivities(v, 0)) {
                    String pkg = r.activityInfo.packageName;
                    if (!seen.add(pkg)) continue;
                    Intent x = new Intent(v);
                    x.setComponent(new android.content.ComponentName(pkg, r.activityInfo.name));
                    x.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    intents.add(x);
                    labels.add(r.loadLabel(pm));
                    icons.add(r.loadIcon(pm));
                }
            }
        } catch (Throwable ignored) { }
        if (withOwn) {
            Intent own = folderIntent(c, dir);
            own.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            intents.add(own);
            labels.add(c.getString(R.string.dl_open_in_launcher));
            try {
                icons.add(pm.getApplicationIcon(c.getPackageName()));
            } catch (Exception e) {
                icons.add(null);
            }
        }
        if (intents.isEmpty()) {
            Toast.makeText(c, R.string.dl_cannot_open, Toast.LENGTH_SHORT).show();
            return;
        }
        if (!ask || !(c instanceof android.app.Activity)) {
            int pick = 0;
            boolean desktopFiles = intents.get(0).getAction() != null
                    && "com.android.desktopfiles.OPEN".equals(intents.get(0).getAction());
            if (!desktopFiles) {
                for (int i = 0; i < intents.size(); i++) {
                    android.content.ComponentName cn = intents.get(i).getComponent();
                    if (cn != null && cn.getPackageName().contains("documentsui")) {
                        pick = i;
                        break;
                    }
                }
            }
            startFolder(c, intents.get(pick));
            return;
        }
        final boolean night = (c.getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        final int sheet = night ? 0xFF2B2D31 : 0xFFEFEFF4;
        final int text = night ? 0xFFE8EAED : 0xFF1F1F1F;
        final float d = c.getResources().getDisplayMetrics().density;
        final android.app.Dialog dlg = new android.app.Dialog(c,
                android.R.style.Theme_DeviceDefault_Dialog_NoActionBar);
        android.widget.LinearLayout col = new android.widget.LinearLayout(c);
        col.setOrientation(android.widget.LinearLayout.VERTICAL);
        android.graphics.drawable.GradientDrawable bg =
                new android.graphics.drawable.GradientDrawable();
        bg.setColor(sheet);
        bg.setCornerRadii(new float[] {28 * d, 28 * d, 28 * d, 28 * d, 0, 0, 0, 0});
        col.setBackground(bg);
        col.setPadding(Math.round(8 * d), Math.round(20 * d), Math.round(8 * d),
                Math.round(24 * d));
        android.widget.TextView title = new android.widget.TextView(c);
        title.setText(dir.getName());
        title.setTextColor(text);
        title.setTextSize(18);
        title.setPadding(Math.round(16 * d), 0, Math.round(16 * d), Math.round(12 * d));
        col.addView(title);
        for (int i = 0; i < intents.size(); i++) {
            final Intent it = intents.get(i);
            android.widget.LinearLayout row = new android.widget.LinearLayout(c);
            row.setOrientation(android.widget.LinearLayout.HORIZONTAL);
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            row.setPadding(Math.round(16 * d), 0, Math.round(16 * d), 0);
            android.util.TypedValue tv = new android.util.TypedValue();
            if (c.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true)) {
                row.setBackgroundResource(tv.resourceId);
            }
            android.widget.ImageView iv = new android.widget.ImageView(c);
            iv.setImageDrawable(icons.get(i));
            row.addView(iv, new android.widget.LinearLayout.LayoutParams(
                    Math.round(40 * d), Math.round(40 * d)));
            android.widget.TextView tx = new android.widget.TextView(c);
            tx.setText(labels.get(i));
            tx.setTextColor(text);
            tx.setTextSize(16);
            tx.setPadding(Math.round(16 * d), 0, 0, 0);
            row.addView(tx);
            row.setOnClickListener(x -> {
                dlg.dismiss();
                startFolder(c, it);
            });
            col.addView(row, new android.widget.LinearLayout.LayoutParams(
                    ViewGroupLP.MATCH, Math.round(60 * d)));
        }
        dlg.setContentView(col);
        android.view.Window w = dlg.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0));
            w.setGravity(android.view.Gravity.BOTTOM);
            w.setLayout(ViewGroupLP.MATCH, ViewGroupLP.WRAP);
            w.setDimAmount(0.5f);
        }
        dlg.show();
    }

    private static final class ViewGroupLP {
        static final int MATCH = android.view.ViewGroup.LayoutParams.MATCH_PARENT;
        static final int WRAP = android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
    }

    private static void startFolder(Context c, Intent i) {
        try {
            c.startActivity(i);
        } catch (Throwable e) {
            android.util.Log.e("DesktopFiles", "open folder failed", e);
            Toast.makeText(c, e.getClass().getSimpleName(), Toast.LENGTH_LONG).show();
        }
    }

    private static List<Intent> folderVariants(Context c, File dir) throws Exception {
        List<Intent> out = new ArrayList<>();
        String root = Environment.getExternalStorageDirectory().getCanonicalPath();
        String path = dir.getCanonicalPath();
        if (path.equals(root) || path.startsWith(root + "/")) {
            String rel = path.length() > root.length() ? path.substring(root.length() + 1) : "";
            Uri doc = android.provider.DocumentsContract.buildDocumentUri(
                    "com.android.externalstorage.documents", "primary:" + rel);
            Intent a = new Intent(Intent.ACTION_VIEW);
            a.setDataAndType(doc, android.provider.DocumentsContract.Document.MIME_TYPE_DIR);
            out.add(a);
            Intent b = new Intent("android.provider.action.BROWSE");
            b.setDataAndType(doc, android.provider.DocumentsContract.Document.MIME_TYPE_DIR);
            out.add(b);
        }
        for (String mime : new String[] {"resource/folder", "vnd.android.document/directory",
                "inode/directory"}) {
            Intent f = new Intent(Intent.ACTION_VIEW);
            f.setDataAndType(Uri.fromFile(dir), mime);
            out.add(f);
        }
        return out;
    }

    /** Optional: the same folder in an installed Files app / DocumentsUI. */
    public static void openExternal(Context c, File dir) {
        chooseFolderApp(c, dir, false);
    }

    public static Intent externalFolderIntent(Context c, File dir) {
        try {
            String root = Environment.getExternalStorageDirectory().getCanonicalPath();
            String path = dir.getCanonicalPath();
            if (path.equals(root) || path.startsWith(root + "/")) {
                String rel = path.length() > root.length() ? path.substring(root.length() + 1) : "";
                Uri doc = android.provider.DocumentsContract.buildDocumentUri(
                        "com.android.externalstorage.documents", "primary:" + rel);
                String[] actions = {Intent.ACTION_VIEW, "android.provider.action.BROWSE"};
                for (String action : actions) {
                    Intent v = new Intent(action);
                    v.setDataAndType(doc, android.provider.DocumentsContract.Document.MIME_TYPE_DIR);
                    v.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                            | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
                    List<android.content.pm.ResolveInfo> l = c.getPackageManager()
                            .queryIntentActivities(v, 0);
                    String pick = null;
                    for (android.content.pm.ResolveInfo r : l) {
                        String pkg = r.activityInfo.packageName;
                        if (pkg.equals(c.getPackageName())) continue;
                        if (pick == null || pick.equals("com.android.documentsui")
                                || pick.equals("com.google.android.documentsui")) {
                            pick = pkg;
                            if (!pkg.contains("documentsui")) break;
                        }
                    }
                    if (pick != null) {
                        v.setPackage(pick);
                        return v;
                    }
                }
            }
        } catch (Exception ignored) { }
        Intent i = new Intent();
        i.setClassName(c.getPackageName(), DesktopFolderActivity.class.getName());
        i.putExtra(DesktopFolderActivity.EXTRA_DIR, dir.getAbsolutePath());
        return i;
    }

    /** Intent that opens the file / folder (links resolve to their target). */
    public static Intent openIntent(Context c, File f) {
        File t = f;
        if (isLink(f)) {
            File x = linkTarget(f);
            if (x != null) t = x;
        }
        Intent i;
        if (t.isDirectory()) {
            i = folderIntent(c, t);
        } else {
            Uri u = mediaUri(c, t);
            if (u == null) u = uriFor(t);
            i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(u, mimeOf(t));
            i.setClipData(android.content.ClipData.newRawUri("", u));
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        }
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return i;
    }

    /** Click handler for items whose intent is the marker intent. Returns true if handled. */
    public static boolean handleClick(Context c, ItemInfo info) {
        if (!isDesktopItem(info)) return false;
        open(c, fileOf(info));
        return true;
    }

    /** Creates a .desktoplink shortcut in the Desktop folder pointing to f. */
    public static File createShortcut(Context c, File target) {
        File dst = unique(root(c), displayName(target) + "." + LINK_EXT);
        try (java.io.FileWriter w = new java.io.FileWriter(dst)) {
            w.write("desktop shortcut\n" + target.getAbsolutePath() + "\n");
            return dst;
        } catch (Exception e) {
            return null;
        }
    }

    public static void open(Context c, File f) {
        File real = f;
        if (isLink(f)) {
            File x = linkTarget(f);
            if (x != null) real = x;
        }
        if (real.isDirectory() && c instanceof android.app.Activity
                && !(c instanceof DesktopFolderActivity)) {
            openFolderAuto(c, real);
            return;
        }
        try {
            if (real.getName().toLowerCase().matches(".*\\.(apk|apks|xapk)$")) {
                Uri u = uriFor(real);
                Intent ins = new Intent(Intent.ACTION_INSTALL_PACKAGE);
                ins.setDataAndType(u, "application/vnd.android.package-archive");
                ins.setClipData(android.content.ClipData.newRawUri("", u));
                ins.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                        | Intent.FLAG_ACTIVITY_NEW_TASK);
                ins.putExtra(Intent.EXTRA_RETURN_RESULT, false);
                try {
                    c.startActivity(ins);
                    return;
                } catch (Exception ex) {
                    Toast.makeText(c, "APK: " + ex, Toast.LENGTH_LONG).show();
                }
            }
            c.startActivity(openIntent(c, f));
        } catch (Exception e) {
            // no app for the exact type: offer every app that can take the file
            try {
                Uri u = uriFor(real);
                Intent g = new Intent(Intent.ACTION_VIEW);
                g.setDataAndType(u, "*/*");
                g.setClipData(android.content.ClipData.newRawUri("", u));
                g.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                Intent ch = Intent.createChooser(g, real.getName());
                ch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                c.startActivity(ch);
            } catch (Exception e2) {
                Toast.makeText(c, R.string.dl_cannot_open, Toast.LENGTH_SHORT).show();
            }
        }
    }

    // ---------------------------------------------------------------- thumbnails

    public static Bitmap thumb(Context c, File f) {
        try {
            if (isLink(f)) {
                File t = linkTarget(f);
                Bitmap base = t != null && t.exists() ? thumb(c, t) : shapedFile(c, f);
                return badge(base);
            }
            if (f.isDirectory()) return shapedFolder(c);
            if (isImage(f)) {
                Bitmap b = decode(f);
                if (b != null) return shapedPhoto(c, b, false);
            } else if (isVideo(f)) {
                Bitmap b = videoFrame(f);
                if (b != null) return shapedPhoto(c, b, true);
            }
            return shapedFile(c, f);
        } catch (Throwable ignored) { }
        return fileIcon(f);
    }

    // ---- shaped icons: built as adaptive icons so they follow the same icon shape as apps ----

    private static final int L = 432; // 108dp adaptive layer at 4x

    private static Bitmap shaped(Context c, Bitmap bg, int bgColor, Bitmap fg) {
        android.graphics.drawable.Drawable back = bg != null
                ? new android.graphics.drawable.BitmapDrawable(c.getResources(), bg)
                : new android.graphics.drawable.ColorDrawable(bgColor);
        android.graphics.drawable.Drawable front = fg != null
                ? new android.graphics.drawable.BitmapDrawable(c.getResources(), fg)
                : new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT);
        android.graphics.drawable.AdaptiveIconDrawable d =
                new android.graphics.drawable.AdaptiveIconDrawable(back, front);
        try (com.android.launcher3.icons.LauncherIcons li =
                     com.android.launcher3.icons.LauncherIcons.obtain(c)) {
            return li.createBadgedIconBitmap(d, Process.myUserHandle(),
                    android.os.Build.VERSION.SDK_INT).icon;
        }
    }

    private static int tone(Context c, int res, int fallback) {
        try {
            return c.getColor(res);
        } catch (Throwable t) {
            return fallback;
        }
    }

    private static Bitmap shapedFolder(Context c) {
        Bitmap fg = Bitmap.createBitmap(L, L, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(fg);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(tone(c, android.R.color.system_accent1_100, 0xFFD3E3FD));
        cv.drawRoundRect(new RectF(126, 138, 232, 198), 14, 14, p);
        p.setColor(tone(c, android.R.color.system_accent1_50, 0xFFECF3FE));
        cv.drawRoundRect(new RectF(114, 166, 318, 292), 20, 20, p);
        return shaped(c, null, tone(c, android.R.color.system_accent1_600, 0xFF3B6EA8), fg);
    }

    private static Bitmap shapedFile(Context c, File f) {
        Bitmap fg = Bitmap.createBitmap(L, L, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(fg);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        float l = 150, t = 112, r = 282, b = 320, fold = 48;
        p.setColor(tone(c, android.R.color.system_accent2_50, 0xFFF1F3F8));
        Path pg = new Path();
        pg.moveTo(l, t); pg.lineTo(r - fold, t); pg.lineTo(r, t + fold); pg.lineTo(r, b);
        pg.lineTo(l, b); pg.close();
        cv.drawPath(pg, p);
        p.setColor(tone(c, android.R.color.system_accent2_200, 0xFFB9C7DA));
        Path fp = new Path();
        fp.moveTo(r - fold, t); fp.lineTo(r - fold, t + fold); fp.lineTo(r, t + fold); fp.close();
        cv.drawPath(fp, p);
        String n = f.getName();
        int dot = n.lastIndexOf('.');
        String ext = dot > 0 && !isLink(f) ? n.substring(dot + 1).toUpperCase() : "";
        if (ext.length() > 4) ext = ext.substring(0, 4);
        if (!ext.isEmpty()) {
            p.setColor(tone(c, android.R.color.system_accent2_800, 0xFF2C3E55));
            p.setTextSize(44);
            p.setFakeBoldText(true);
            p.setTextAlign(Paint.Align.CENTER);
            cv.drawText(ext, (l + r) / 2f, b - 36, p);
        }
        return shaped(c, null, tone(c, android.R.color.system_accent2_600, 0xFF55667D), fg);
    }

    private static Bitmap shapedPhoto(Context c, Bitmap src, boolean video) {
        // Same drawing as the Desktop Launcher (Thumbs.kt): photo fitted whole, video = film strip.
        Bitmap fg = Bitmap.createBitmap(L, L, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(fg);
        boolean themed = false;
        try {
            themed = com.android.launcher3.util.Themes.isThemedIconEnabled(c);
        } catch (Throwable ignored) { }
        final float s = L * 0.74f / 1.5f;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        if (!video) {
            float sc = Math.min(s / src.getWidth(), s / src.getHeight());
            float w = src.getWidth() * sc, h = src.getHeight() * sc;
            float l = (L - w) / 2f, t = (L - h) / 2f;
            android.graphics.Shader sh = new android.graphics.BitmapShader(src,
                    android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP);
            android.graphics.Matrix m = new android.graphics.Matrix();
            m.setScale(sc, sc);
            m.postTranslate(l, t);
            sh.setLocalMatrix(m);
            p.setShader(sh);
            float r = s * 0.06f;
            cv.drawRoundRect(new RectF(l, t, l + w, t + h), r, r, p);
        } else {
            cv.translate((L - s) / 2f, (L - s) / 2f);
            Paint q = new Paint(Paint.ANTI_ALIAS_FLAG);
            q.setColor(themed ? tone(c, android.R.color.system_accent1_100, 0xFFD3E3FD)
                    : 0xFFECEFF1);
            int n = 5;
            float hw = s * 0.08f;
            float gap = (s - n * hw) / (n + 1);
            boolean portrait = src.getHeight() > src.getWidth() * 1.05f;
            for (int i = 0; i < n; i++) {
                float x = gap + i * (hw + gap);
                if (portrait) {
                    cv.drawRoundRect(new RectF(s * 0.02f, x, s * 0.02f + hw, x + hw),
                            hw * 0.3f, hw * 0.3f, q);
                    cv.drawRoundRect(new RectF(s * 0.98f - hw, x, s * 0.98f, x + hw),
                            hw * 0.3f, hw * 0.3f, q);
                } else {
                    cv.drawRoundRect(new RectF(x, s * 0.02f, x + hw, s * 0.02f + hw),
                            hw * 0.3f, hw * 0.3f, q);
                    cv.drawRoundRect(new RectF(x, s * 0.98f - hw, x + hw, s * 0.98f),
                            hw * 0.3f, hw * 0.3f, q);
                }
            }
            RectF r = portrait ? new RectF(s * 0.17f, 0, s * 0.83f, s)
                    : new RectF(0, s * 0.17f, s, s * 0.83f);
            float sc = Math.max(r.width() / src.getWidth(), r.height() / src.getHeight());
            android.graphics.Matrix m = new android.graphics.Matrix();
            m.setScale(sc, sc);
            m.postTranslate(r.left + (r.width() - src.getWidth() * sc) / 2f,
                    r.top + (r.height() - src.getHeight() * sc) / 2f);
            android.graphics.Shader sh = new android.graphics.BitmapShader(src,
                    android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP);
            sh.setLocalMatrix(m);
            p.setShader(sh);
            cv.drawRoundRect(r, s * 0.05f, s * 0.05f, p);
        }
        int back = themed ? tone(c, android.R.color.system_accent2_800, 0xFF2C3E55)
                : (video ? 0xFF161616 : 0xFF263238);
        return shaped(c, null, back, fg);
    }

    private static Bitmap decode(File f) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getAbsolutePath(), o);
        int s = 1;
        while (o.outWidth / (s * 2) >= S && o.outHeight / (s * 2) >= S) s *= 2;
        o = new BitmapFactory.Options();
        o.inSampleSize = s;
        return BitmapFactory.decodeFile(f.getAbsolutePath(), o);
    }

    private static Bitmap videoFrame(File f) {
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(f.getAbsolutePath());
            return r.getFrameAtTime(1000000);
        } catch (Exception e) {
            return null;
        } finally {
            try { r.release(); } catch (Exception ignored) { }
        }
    }

    private static void centerCrop(Canvas cv, Bitmap b, RectF dst, Paint p) {
        float sc = Math.max(dst.width() / b.getWidth(), dst.height() / b.getHeight());
        float w = b.getWidth() * sc, h = b.getHeight() * sc;
        float l = dst.left + (dst.width() - w) / 2, t = dst.top + (dst.height() - h) / 2;
        cv.save();
        cv.clipRect(dst);
        cv.drawBitmap(b, null, new RectF(l, t, l + w, t + h), p);
        cv.restore();
    }

    private static Bitmap photoFrame(Bitmap src) {
        Bitmap out = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(out);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        p.setColor(Color.WHITE);
        p.setShadowLayer(4, 0, 2, 0x66000000);
        RectF outer = new RectF(16, 16, S - 16, S - 16);
        cv.drawRoundRect(outer, 10, 10, p);
        p.setShadowLayer(0, 0, 0, 0);
        RectF inner = new RectF(outer.left + 7, outer.top + 7, outer.right - 7, outer.bottom - 7);
        centerCrop(cv, src, inner, p);
        return out;
    }

    private static Bitmap filmFrame(Bitmap src) {
        Bitmap out = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(out);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        RectF box = new RectF(12, 24, S - 12, S - 24);
        p.setColor(0xFF202020);
        cv.drawRoundRect(box, 8, 8, p);
        if (src != null) {
            centerCrop(cv, src, new RectF(box.left, box.top + 22, box.right, box.bottom - 22), p);
        }
        // film strips with perforations
        p.setColor(0xFF111111);
        cv.drawRect(box.left, box.top, box.right, box.top + 22, p);
        cv.drawRect(box.left, box.bottom - 22, box.right, box.bottom, p);
        p.setColor(Color.WHITE);
        float x = box.left + 8;
        while (x + 10 < box.right - 4) {
            cv.drawRoundRect(new RectF(x, box.top + 6, x + 10, box.top + 16), 2, 2, p);
            cv.drawRoundRect(new RectF(x, box.bottom - 16, x + 10, box.bottom - 6), 2, 2, p);
            x += 18;
        }
        // play mark
        p.setColor(0xCCFFFFFF);
        Path tri = new Path();
        float cx = S / 2f, cy = S / 2f;
        tri.moveTo(cx - 12, cy - 16); tri.lineTo(cx - 12, cy + 16); tri.lineTo(cx + 16, cy);
        tri.close();
        cv.drawPath(tri, p);
        return out;
    }

    private static Bitmap folderIcon() {
        Bitmap out = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(out);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(0xFFE0A526);
        cv.drawRoundRect(new RectF(20, 40, 92, 80), 10, 10, p);
        p.setColor(0xFFFFC83D);
        p.setShadowLayer(4, 0, 2, 0x55000000);
        cv.drawRoundRect(new RectF(20, 56, S - 20, S - 36), 12, 12, p);
        return out;
    }

    private static Bitmap fileIcon(File f) {
        Bitmap out = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(out);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(Color.WHITE);
        p.setShadowLayer(4, 0, 2, 0x66000000);
        float l = 46, t = 22, r = S - 46, b = S - 22, fold = 34;
        Path pg = new Path();
        pg.moveTo(l, t); pg.lineTo(r - fold, t); pg.lineTo(r, t + fold); pg.lineTo(r, b);
        pg.lineTo(l, b); pg.close();
        cv.drawPath(pg, p);
        p.setShadowLayer(0, 0, 0, 0);
        p.setColor(0xFFCFD8DC);
        Path fp = new Path();
        fp.moveTo(r - fold, t); fp.lineTo(r - fold, t + fold); fp.lineTo(r, t + fold); fp.close();
        cv.drawPath(fp, p);
        String n = f.getName();
        int dot = n.lastIndexOf('.');
        String ext = dot > 0 && !isLink(f) ? n.substring(dot + 1).toUpperCase() : "";
        if (ext.length() > 4) ext = ext.substring(0, 4);
        if (!ext.isEmpty()) {
            p.setColor(0xFF455A64);
            p.setTextSize(30);
            p.setFakeBoldText(true);
            p.setTextAlign(Paint.Align.CENTER);
            cv.drawText(ext, S / 2f, b - 36, p);
        }
        return out;
    }

    /** Draws the shortcut arrow badge at bottom-left. */
    private static Bitmap badge(Bitmap base) {
        Bitmap out = base.copy(Bitmap.Config.ARGB_8888, true);
        Canvas cv = new Canvas(out);
        cv.scale(out.getWidth() / (float) S, out.getHeight() / (float) S);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        float r = 26, cx = 36, cy = S - 36;
        p.setColor(Color.WHITE);
        p.setShadowLayer(3, 0, 1, 0x66000000);
        cv.drawCircle(cx, cy, r, p);
        p.setShadowLayer(0, 0, 0, 0);
        p.setColor(0xFF1E88E5);
        Path a = new Path();
        a.moveTo(cx - 10, cy + 10); a.lineTo(cx - 10, cy + 4);
        a.lineTo(cx + 2, cy - 4); a.lineTo(cx + 2, cy - 12); a.lineTo(cx + 14, cy);
        a.lineTo(cx + 2, cy + 12); a.lineTo(cx + 2, cy + 4); a.lineTo(cx - 6, cy + 10);
        a.close();
        cv.drawPath(a, p);
        return out;
    }

    // ---------------------------------------------------------------- home items

    public static boolean isDesktopItem(ItemInfo info) {
        return info != null && info.getIntent() != null
                && info.getIntent().hasExtra(EXTRA_PATH);
    }

    /** Adds the marker to an intent that opens the file (used for search results). */
    public static Intent withMarker(Intent i, File f) {
        i.putExtra(EXTRA_PATH, f.getAbsolutePath());
        return i;
    }

    public static File fileOf(ItemInfo info) {
        if (!isDesktopItem(info)) return null;
        return new File(info.getIntent().getStringExtra(EXTRA_PATH));
    }

    public static WorkspaceItemInfo makeItem(Context c, File f) {
        WorkspaceItemInfo w = new WorkspaceItemInfo();
        // long names (brackets, mixed scripts) made the home label drift to one side:
        // keep the label short and left-to-right so it stays centred under the icon
        String shown = displayName(f);
        if (shown.length() > 18) shown = shown.substring(0, 17).trim() + "\u2026";
        w.title = "\u200E" + shown;
        w.user = Process.myUserHandle();
        // Marker intent: it resolves to no activity (so the model does not treat it as a
        // system app and drop it); ItemClickHandler opens the file itself.
        Intent i = new Intent(ACTION_ITEM);
        i.putExtra(EXTRA_PATH, f.getAbsolutePath());
        w.intent = i;
        w.container = LauncherSettings.Favorites.CONTAINER_DESKTOP;
        w.bitmap = BitmapInfo.fromBitmap(thumb(c, f));
        return w;
    }

    /** Adds missing Desktop items to Home and removes items whose file is gone. */
    public static void syncHome(Context ctx) {
        final Context c = ctx.getApplicationContext();
        LauncherAppState.getInstance(c).getModel().enqueueModelUpdateTask(
                new BaseModelUpdateTask() {
            @Override
            public void execute(LauncherAppState app, BgDataModel dataModel, AllAppsList apps) {
                File dir = root(c);
                Set<String> have = new HashSet<>();
                final Set<Integer> gone = new HashSet<>();
                // icons are now drawn in the system icon shape: rebuild the old ones once
                final android.content.SharedPreferences sp =
                        c.getSharedPreferences("dl_files", Context.MODE_PRIVATE);
                final boolean rebuild = !sp.getBoolean("shaped_icons_v4", false);
                synchronized (dataModel) {
                    for (ItemInfo it : dataModel.itemsIdMap) {
                        if (!isDesktopItem(it)) continue;
                        File f = fileOf(it);
                        if (f.exists() && !rebuild) have.add(f.getAbsolutePath());
                        else gone.add(it.id);
                    }
                }
                final List<Pair<ItemInfo, Object>> add = new ArrayList<>();
                for (File f : list(dir)) {
                    if (!have.contains(f.getAbsolutePath())) {
                        add.add(Pair.create(makeItem(c, f), null));
                    }
                }
                if (rebuild) sp.edit().putBoolean("shaped_icons_v4", true).apply();
                if (!gone.isEmpty()) {
                    deleteAndBindComponentsRemoved((info, cn) -> gone.contains(info.id));
                }
                if (!add.isEmpty()) {
                    new Handler(Looper.getMainLooper()).post(
                            () -> app.getModel().addAndBindAddedWorkspaceItems(add));
                }
            }
        });
    }

    /** Asks once for the contacts permission (used by the search). */
    public static void askPermissionsOnce(android.app.Activity a) {
        try {
            android.content.SharedPreferences sp =
                    a.getSharedPreferences("desktop_files", Context.MODE_PRIVATE);
            if (sp.getBoolean("asked_contacts", false)) return;
            sp.edit().putBoolean("asked_contacts", true).apply();
            if (a.checkSelfPermission(android.Manifest.permission.READ_CONTACTS)
                    != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                a.requestPermissions(new String[] {android.Manifest.permission.READ_CONTACTS},
                        4711);
            }
        } catch (Exception ignored) { }
    }

    // ---------------------------------------------------------------- dialogs

    public interface Done { void run(String name); }

    public static void askName(Context c, String title, String initial, Done done) {
        EditText e = new EditText(c);
        e.setText(initial);
        e.setSingleLine(true);
        e.selectAll();
        AlertDialog d = new AlertDialog.Builder(c)
                .setTitle(title)
                .setView(e)
                .setPositiveButton(R.string.dl_ok, (x, y) -> {
                    String n = e.getText().toString().trim().replace("/", "");
                    if (!n.isEmpty()) done.run(n);
                })
                .setNegativeButton(R.string.dl_cancel, null)
                .create();
        d.show();
    }

    // ---------------------------------------------------------------- "New" popup on Home

    /** Extra item for the Home long-press popup. */
    public static OptionItem newOption(Launcher l, RectF target) {
        sLastTarget = new RectF(target);
        return new OptionItem(l, R.string.dl_new, R.drawable.ic_dl_new,
                StatsLogManager.LauncherEvent.IGNORE, v -> {
            showNewMenu(Launcher.getLauncher(v.getContext()));
            return true;
        });
    }

    private static void showNewMenu(Launcher l) {
        final File dir = root(l);
        ArrayList<OptionItem> items = new ArrayList<>();
        items.add(new OptionItem(l, R.string.dl_file, R.drawable.ic_dl_file,
                StatsLogManager.LauncherEvent.IGNORE, v -> {
            askName(l, l.getString(R.string.dl_file), l.getString(R.string.dl_new_file_name),
                    n -> { create(dir, n, false); syncHome(l); });
            return true;
        }));
        items.add(new OptionItem(l, R.string.dl_folder, R.drawable.ic_dl_folder,
                StatsLogManager.LauncherEvent.IGNORE, v -> {
            askName(l, l.getString(R.string.dl_folder),
                    l.getString(R.string.dl_new_folder_name),
                    n -> { create(dir, n, true); syncHome(l); });
            return true;
        }));
        if (hasClip()) {
            items.add(new OptionItem(l, R.string.dl_paste, R.drawable.ic_dl_paste,
                    StatsLogManager.LauncherEvent.IGNORE, v -> {
                paste(dir);
                syncHome(l);
                return true;
            }));
        }
        OptionsPopupView.show(l, sLastTarget, items, false);
    }

    // ---------------------------------------------------------------- long-press on Home items

    private static class Act extends SystemShortcut<Launcher> {
        private final Runnable mRun;
        Act(int icon, int label, Launcher l, ItemInfo info, Runnable r) {
            super(icon, label, l, info);
            mRun = r;
        }
        @Override
        public void onClick(View view) {
            com.android.launcher3.AbstractFloatingView.closeAllOpenViews(mTarget);
            mRun.run();
        }
    }

    private static SystemShortcut.Factory<Launcher> act(int icon, int label, int kind) {
        return (l, info) -> {
            if (!isDesktopItem(info)) return null;
            final File f = fileOf(info);
            if (kind == 4) {
                String root = root(l).getAbsolutePath() + File.separator;
                if (f.getAbsolutePath().startsWith(root) || !f.exists()) return null;
            }
            if (kind == 5 && !(f.isDirectory() && hasClip())) return null;
            return new Act(icon, label, l, info, () -> {
                switch (kind) {
                    case 0: setClip(f, false); break;
                    case 1: setClip(f, true); break;
                    case 2:
                        askName(l, l.getString(R.string.dl_rename), f.getName(), n -> {
                            rename(f, n);
                            // old icon is stale: syncHome removes it and adds the new one
                            syncHome(l);
                        });
                        return;
                    case 3: delete(f); syncHome(l); return;
                    case 4:
                        createShortcut(l, f);
                        syncHome(l);
                        return;
                    case 5: paste(f); syncHome(l); return;
                    default: break;
                }
            });
        };
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static SystemShortcut.Factory guard(SystemShortcut.Factory orig) {
        return (SystemShortcut.Factory<Launcher>) (l, info) ->
                isDesktopItem(info) ? null : (SystemShortcut<Launcher>) orig.getShortcut(l, info);
    }

    /** Shortcut factories to show in the popup of Home items. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static java.util.stream.Stream<SystemShortcut.Factory> shortcuts(
            java.util.stream.Stream<SystemShortcut.Factory> base) {
        return java.util.stream.Stream.concat(
                base.map(DesktopFiles::guard),
                java.util.stream.Stream.of(
                        (SystemShortcut.Factory) act(R.drawable.ic_dl_new, R.string.dl_shortcut, 4),
                        (SystemShortcut.Factory) act(R.drawable.ic_dl_paste, R.string.dl_paste, 5),
                        (SystemShortcut.Factory) act(R.drawable.ic_dl_copy, R.string.dl_copy, 0),
                        (SystemShortcut.Factory) act(R.drawable.ic_dl_cut, R.string.dl_cut, 1),
                        (SystemShortcut.Factory) act(R.drawable.ic_dl_rename, R.string.dl_rename, 2),
                        (SystemShortcut.Factory) act(R.drawable.ic_dl_delete, R.string.dl_delete, 3)));
    }

    // ---------------------------------------------------------------- search

    /** Returns matching files / folders from Desktop (recursive) and common media folders. */
    public static List<File> search(Context c, String q, int max) {
        String ql = q.toLowerCase();
        List<File> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        List<File> roots = new ArrayList<>();
        roots.add(root(c));
        File ext = Environment.getExternalStorageDirectory();
        for (String n : new String[] {"Download", "Documents", "DCIM", "Pictures", "Movies",
                "Music"}) {
            roots.add(new File(ext, n));
        }
        deadline = System.currentTimeMillis() + 700;
        for (File r : roots) {
            walk(r, ql, out, seen, max, 0);
            if (out.size() >= max) break;
        }
        return out;
    }

    private static volatile long deadline;

    private static void walk(File dir, String ql, List<File> out, Set<String> seen, int max,
            int depth) {
        if (depth > 4 || out.size() >= max || System.currentTimeMillis() > deadline) return;
        File[] kids = dir.listFiles();
        if (kids == null) return;
        for (File k : kids) {
            if (out.size() >= max) return;
            if (k.getName().startsWith(".")) continue;
            if (k.getName().toLowerCase().contains(ql) && seen.add(k.getAbsolutePath())) {
                out.add(k);
            }
            if (k.isDirectory()) walk(k, ql, out, seen, max, depth + 1);
        }
    }
}
