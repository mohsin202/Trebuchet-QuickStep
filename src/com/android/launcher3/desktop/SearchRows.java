package com.android.launcher3.desktop;

import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.TextView;

import com.android.launcher3.R;
import com.android.launcher3.allapps.AllAppsGridAdapter.AdapterItem;

import java.io.File;

/** Views for the list-style search results (settings, contacts, files). */
public final class SearchRows {

    private SearchRows() { }

    private static int dp(Context c, int v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    private static int attr(Context c, int a, int def) {
        TypedArray t = c.obtainStyledAttributes(new int[] {a});
        try { return t.getColor(0, def); } finally { t.recycle(); }
    }

    public static View createHeader(Context c) {
        TextView t = new TextView(c);
        t.setTextSize(13);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(attr(c, android.R.attr.colorAccent, 0xFF1E88E5));
        t.setPadding(dp(c, 24), dp(c, 14), dp(c, 24), dp(c, 4));
        t.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return t;
    }

    public static void bindHeader(View v, AdapterItem item) {
        ((TextView) v).setText(item.rowTitle);
    }

    public static View createRow(Context c) {
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(c, 24), dp(c, 6), dp(c, 24), dp(c, 6));
        row.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(c, 60)));
        row.setBackgroundResource(android.R.drawable.list_selector_background);

        ImageView img = new ImageView(c);
        img.setScaleType(ImageView.ScaleType.FIT_CENTER);
        row.addView(img, new LinearLayout.LayoutParams(dp(c, 44), dp(c, 44)));

        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        cp.leftMargin = dp(c, 14);
        row.addView(col, cp);

        TextView title = new TextView(c);
        title.setTextSize(16);
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        title.setTextColor(attr(c, android.R.attr.textColorPrimary, 0xFF202020));
        col.addView(title);
        TextView sub = new TextView(c);
        sub.setTextSize(12);
        sub.setSingleLine(true);
        sub.setEllipsize(android.text.TextUtils.TruncateAt.START);
        sub.setTextColor(attr(c, android.R.attr.textColorSecondary, 0xFF707070));
        col.addView(sub);

        row.setTag(R.id.dl_row_views, new View[] {img, title, sub});
        return row;
    }

    public static void bindRow(View v, AdapterItem item) {
        View[] t = (View[]) v.getTag(R.id.dl_row_views);
        ImageView img = (ImageView) t[0];
        TextView title = (TextView) t[1];
        TextView sub = (TextView) t[2];
        title.setText(item.rowTitle);
        sub.setText(item.rowSubtitle);
        sub.setVisibility(item.rowSubtitle == null || item.rowSubtitle.isEmpty()
                ? View.GONE : View.VISIBLE);
        img.setImageBitmap(item.rowIcon);
        v.setOnClickListener(x -> {
            if (item.rowAction != null) item.rowAction.run();
        });
        if (item.rowFile != null) {
            v.setOnLongClickListener(x -> {
                showFileMenu(x, item.rowFile);
                return true;
            });
        } else {
            v.setOnLongClickListener(null);
            v.setLongClickable(false);
        }
    }

    private static void showFileMenu(View anchor, File f) {
        Context c = anchor.getContext();
        PopupMenu m = new PopupMenu(c, anchor);
        m.getMenu().add(0, 1, 0, R.string.dl_copy);
        m.getMenu().add(0, 2, 1, R.string.dl_cut);
        if (f.isDirectory() && DesktopFiles.hasClip()) {
            m.getMenu().add(0, 3, 2, R.string.dl_paste);
        }
        String rootPath = DesktopFiles.root(c).getAbsolutePath() + File.separator;
        if (!f.getAbsolutePath().startsWith(rootPath)) {
            m.getMenu().add(0, 4, 3, R.string.dl_shortcut);
        }
        m.getMenu().add(0, 5, 4, R.string.dl_rename);
        m.getMenu().add(0, 6, 5, R.string.dl_delete);
        m.setOnMenuItemClickListener(i -> {
            switch (i.getItemId()) {
                case 1: DesktopFiles.setClip(f, false); break;
                case 2: DesktopFiles.setClip(f, true); break;
                case 3: DesktopFiles.paste(f); DesktopFiles.syncHome(c); break;
                case 4:
                    DesktopFiles.createShortcut(c, f);
                    DesktopFiles.syncHome(c);
                    break;
                case 5:
                    DesktopFiles.askName(c, c.getString(R.string.dl_rename), f.getName(), n -> {
                        DesktopFiles.rename(f, n);
                        DesktopFiles.syncHome(c);
                    });
                    break;
                default:
                    DesktopFiles.delete(f);
                    DesktopFiles.syncHome(c);
            }
            return true;
        });
        m.show();
    }
}
