package com.android.launcher3.desktop;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;

/** Exposes Desktop files to other apps so that "open with" works. */
public class DesktopProvider extends ContentProvider {

    @Override
    public boolean onCreate() {
        // runs at process start: installs the temporary crash / diagnostics logger
        DiagLog.install(getContext());
        return true;
    }

    private File resolve(Uri uri) throws FileNotFoundException {
        File f = DesktopFiles.fileFromUri(uri);
        if (f == null) throw new FileNotFoundException();
        try {
            String p = f.getCanonicalPath();
            String ext = Environment.getExternalStorageDirectory().getCanonicalPath();
            File app = getContext().getExternalFilesDir(null);
            boolean ok = p.startsWith(ext + File.separator)
                    || (app != null && p.startsWith(app.getCanonicalPath() + File.separator));
            if (!ok) throw new FileNotFoundException("denied");
        } catch (java.io.IOException e) {
            throw new FileNotFoundException();
        }
        return f;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        return ParcelFileDescriptor.open(resolve(uri), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] args,
            String sort) {
        try {
            File f = resolve(uri);
            MatrixCursor c = new MatrixCursor(new String[] {
                    OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE});
            c.addRow(new Object[] {f.getName(), f.length()});
            return c;
        } catch (FileNotFoundException e) {
            return null;
        }
    }

    @Override
    public String getType(Uri uri) {
        File f = DesktopFiles.fileFromUri(uri);
        return f == null ? null : DesktopFiles.mimeOf(f);
    }

    @Override
    public Uri insert(Uri uri, ContentValues v) { return null; }

    @Override
    public int delete(Uri uri, String s, String[] a) { return 0; }

    @Override
    public int update(Uri uri, ContentValues v, String s, String[] a) { return 0; }
}
