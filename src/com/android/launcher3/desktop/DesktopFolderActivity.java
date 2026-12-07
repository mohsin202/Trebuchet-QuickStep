package com.android.launcher3.desktop;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.TextView;

import com.android.launcher3.R;

import java.io.File;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Simple Desktop folder browser with the same thumbnails and file operations as Home. */
public class DesktopFolderActivity extends Activity {

    public static final String EXTRA_DIR = "dl_dir";

    private File mDir;
    private File[] mFiles = new File[0];
    private TextView mEmpty;
    private final Map<String, Bitmap> mThumbs = new HashMap<>();
    private final ExecutorService mExec = Executors.newSingleThreadExecutor();
    private final Handler mMain = new Handler(Looper.getMainLooper());
    private BaseAdapter mAdapter;

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        String p = getIntent().getStringExtra(EXTRA_DIR);
        mDir = p != null ? new File(p) : DesktopFiles.root(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF121212);
        root.setFitsSystemWindows(true);

        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(16), dp(8), dp(8), dp(8));
        TextView title = new TextView(this);
        title.setText(mDir.getName());
        title.setTextColor(Color.WHITE);
        title.setTextSize(20);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        bar.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView ext = new TextView(this);
        ext.setText("\u2197");
        ext.setTextColor(Color.WHITE);
        ext.setTextSize(24);
        ext.setGravity(Gravity.CENTER);
        ext.setOnClickListener(v -> DesktopFiles.openExternal(this, mDir));
        bar.addView(ext, new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView plus = new TextView(this);
        plus.setText("+");
        plus.setTextColor(Color.WHITE);
        plus.setTextSize(28);
        plus.setGravity(Gravity.CENTER);
        plus.setOnClickListener(this::showNewMenu);
        bar.addView(plus, new LinearLayout.LayoutParams(dp(48), dp(48)));
        root.addView(bar);

        GridView grid = new GridView(this);
        grid.setNumColumns(GridView.AUTO_FIT);
        grid.setColumnWidth(dp(92));
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setVerticalSpacing(dp(8));
        grid.setPadding(dp(8), dp(8), dp(8), dp(8));
        mAdapter = new Adapter(this);
        grid.setAdapter(mAdapter);
        grid.setOnItemClickListener((a, v, pos, id) -> DesktopFiles.open(this, mFiles[pos]));
        grid.setOnItemLongClickListener((a, v, pos, id) -> {
            showItemMenu(v, mFiles[pos]);
            return true;
        });
        root.addView(grid, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        mEmpty = new TextView(this);
        mEmpty.setText(R.string.dl_empty);
        mEmpty.setTextColor(0x99FFFFFF);
        mEmpty.setGravity(Gravity.CENTER);
        mEmpty.setPadding(0, dp(24), 0, dp(24));
        root.addView(mEmpty);

        setContentView(root);
    }

    @Override
    protected void onResume() {
        super.onResume();
        reload();
    }

    @Override
    protected void onDestroy() {
        mExec.shutdownNow();
        super.onDestroy();
    }

    private void reload() {
        mFiles = DesktopFiles.list(mDir);
        mEmpty.setVisibility(mFiles.length == 0 ? View.VISIBLE : View.GONE);
        mAdapter.notifyDataSetChanged();
    }

    private void showNewMenu(View anchor) {
        PopupMenu m = new PopupMenu(this, anchor);
        m.getMenu().add(0, 1, 0, R.string.dl_file);
        m.getMenu().add(0, 2, 1, R.string.dl_folder);
        if (DesktopFiles.hasClip()) m.getMenu().add(0, 3, 2, R.string.dl_paste);
        m.setOnMenuItemClickListener(i -> {
            switch (i.getItemId()) {
                case 1:
                    DesktopFiles.askName(this, getString(R.string.dl_file),
                            getString(R.string.dl_new_file_name),
                            n -> { DesktopFiles.create(mDir, n, false); reload(); });
                    break;
                case 2:
                    DesktopFiles.askName(this, getString(R.string.dl_folder),
                            getString(R.string.dl_new_folder_name),
                            n -> { DesktopFiles.create(mDir, n, true); reload(); });
                    break;
                default:
                    DesktopFiles.paste(mDir);
                    reload();
            }
            return true;
        });
        m.show();
    }

    private void showItemMenu(View anchor, File f) {
        PopupMenu m = new PopupMenu(this, anchor);
        m.getMenu().add(0, 1, 0, R.string.dl_copy);
        m.getMenu().add(0, 2, 1, R.string.dl_cut);
        m.getMenu().add(0, 3, 2, R.string.dl_rename);
        m.getMenu().add(0, 4, 3, R.string.dl_delete);
        m.setOnMenuItemClickListener(i -> {
            switch (i.getItemId()) {
                case 1: DesktopFiles.setClip(f, false); break;
                case 2: DesktopFiles.setClip(f, true); break;
                case 3:
                    DesktopFiles.askName(this, getString(R.string.dl_rename), f.getName(),
                            n -> { DesktopFiles.rename(f, n); mThumbs.remove(f.getAbsolutePath());
                                reload(); });
                    break;
                default:
                    DesktopFiles.delete(f);
                    reload();
            }
            return true;
        });
        m.show();
    }

    private class Adapter extends BaseAdapter {
        private final Context mCtx;
        Adapter(Context c) { mCtx = c; }

        @Override public int getCount() { return mFiles.length; }
        @Override public Object getItem(int i) { return mFiles[i]; }
        @Override public long getItemId(int i) { return i; }

        @Override
        public View getView(int pos, View convert, ViewGroup parent) {
            LinearLayout row;
            ImageView img;
            TextView txt;
            if (convert == null) {
                row = new LinearLayout(mCtx);
                row.setOrientation(LinearLayout.VERTICAL);
                row.setGravity(Gravity.CENTER_HORIZONTAL);
                img = new ImageView(mCtx);
                row.addView(img, new LinearLayout.LayoutParams(dp(64), dp(64)));
                txt = new TextView(mCtx);
                txt.setTextColor(Color.WHITE);
                txt.setTextSize(12);
                txt.setMaxLines(2);
                txt.setEllipsize(android.text.TextUtils.TruncateAt.END);
                txt.setGravity(Gravity.CENTER);
                row.addView(txt);
                row.setTag(new View[] {img, txt});
            } else {
                row = (LinearLayout) convert;
            }
            View[] t = (View[]) row.getTag();
            img = (ImageView) t[0];
            txt = (TextView) t[1];
            File f = mFiles[pos];
            txt.setText(DesktopFiles.displayName(f));
            String key = f.getAbsolutePath();
            Bitmap bm = mThumbs.get(key);
            img.setTag(key);
            if (bm != null) {
                img.setImageBitmap(bm);
            } else {
                img.setImageDrawable(null);
                final ImageView target = img;
                mExec.execute(() -> {
                    Bitmap r = DesktopFiles.thumb(mCtx, f);
                    mMain.post(() -> {
                        mThumbs.put(key, r);
                        if (key.equals(target.getTag())) target.setImageBitmap(r);
                    });
                });
            }
            return row;
        }
    }
}
