package com.android.launcher3.desktop;

import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Paint;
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
        final Context c = anchor.getContext();
        final java.util.List<Object[]> items = new java.util.ArrayList<>();
        items.add(new Object[] {R.drawable.ic_dl_copy, R.string.dl_copy,
                (Runnable) () -> DesktopFiles.setClip(f, false)});
        items.add(new Object[] {R.drawable.ic_dl_cut, R.string.dl_cut,
                (Runnable) () -> DesktopFiles.setClip(f, true)});
        if (f.isDirectory() && DesktopFiles.hasClip()) {
            items.add(new Object[] {R.drawable.ic_dl_paste, R.string.dl_paste,
                    (Runnable) () -> { DesktopFiles.paste(f); DesktopFiles.syncHome(c); }});
        }
        String rootPath = DesktopFiles.root(c).getAbsolutePath() + File.separator;
        if (!f.getAbsolutePath().startsWith(rootPath)) {
            items.add(new Object[] {R.drawable.ic_dl_new, R.string.dl_shortcut,
                    (Runnable) () -> {
                        DesktopFiles.createShortcut(c, f);
                        DesktopFiles.syncHome(c);
                    }});
        }
        items.add(new Object[] {R.drawable.ic_dl_rename, R.string.dl_rename, (Runnable) () ->
                DesktopFiles.askName(c, c.getString(R.string.dl_rename), f.getName(), n -> {
                    DesktopFiles.rename(f, n);
                    DesktopFiles.syncHome(c);
                })});
        items.add(new Object[] {R.drawable.ic_dl_delete, R.string.dl_delete, (Runnable) () -> {
            DesktopFiles.delete(f);
            DesktopFiles.syncHome(c);
        }});

        final float d = c.getResources().getDisplayMetrics().density;
        final int color = com.android.launcher3.util.Themes.getAttrColor(c, R.attr.popupColorPrimary);
        final int itemH = Math.round(56 * d);
        final int gap = Math.round(4 * d);
        final int arrowH = Math.round(10 * d);
        final int arrowW = Math.round(12 * d);
        final int arrowStart = Math.round(20 * d);

        int[] loc = new int[2];
        anchor.getLocationOnScreen(loc);
        final int popupH = items.size() * (itemH + gap) + arrowH;
        final boolean above = loc[1] - popupH > Math.round(72 * d);

        android.widget.LinearLayout box = new android.widget.LinearLayout(c);
        box.setOrientation(android.widget.LinearLayout.VERTICAL);
        final android.widget.PopupWindow pw = new android.widget.PopupWindow(box,
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, true);
        pw.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0));
        pw.setElevation(8 * d);

        final Paint arrowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        arrowPaint.setColor(color);
        View arrow = new View(c) {
            @Override
            protected void onDraw(android.graphics.Canvas cv) {
                android.graphics.Path t = new android.graphics.Path();
                if (above) {   // points down to the icon
                    t.moveTo(0, 0); t.lineTo(getWidth(), 0); t.lineTo(getWidth() / 2f, getHeight());
                } else {       // points up to the icon
                    t.moveTo(0, getHeight()); t.lineTo(getWidth(), getHeight());
                    t.lineTo(getWidth() / 2f, 0);
                }
                t.close();
                cv.drawPath(t, arrowPaint);
            }
        };
        android.widget.LinearLayout.LayoutParams alp =
                new android.widget.LinearLayout.LayoutParams(arrowW, arrowH);
        alp.setMarginStart(arrowStart);

        if (!above) box.addView(arrow, alp);
        android.view.LayoutInflater inf = android.view.LayoutInflater.from(c);
        final float big = 16 * d, small = 4 * d;
        for (int n = 0; n < items.size(); n++) {
            Object[] it = items.get(n);
            com.android.launcher3.shortcuts.DeepShortcutView v =
                    (com.android.launcher3.shortcuts.DeepShortcutView)
                            inf.inflate(R.layout.system_shortcut, box, false);
            android.graphics.drawable.GradientDrawable bg =
                    new android.graphics.drawable.GradientDrawable();
            bg.setColor(color);
            float top = n == 0 ? big : small;
            float bottom = n == items.size() - 1 ? big : small;
            bg.setCornerRadii(new float[] {top, top, top, top, bottom, bottom, bottom, bottom});
            v.setBackground(bg);
            v.getIconView().setBackgroundResource((Integer) it[0]);
            v.getBubbleText().setText((Integer) it[1]);
            final Runnable run = (Runnable) it[2];
            v.setOnClickListener(x -> {
                pw.dismiss();
                run.run();
            });
            android.widget.LinearLayout.LayoutParams lp =
                    (android.widget.LinearLayout.LayoutParams) v.getLayoutParams();
            lp.bottomMargin = n == items.size() - 1 ? 0 : gap;
            box.addView(v, lp);
        }
        if (above) box.addView(arrow, alp);

        int x = loc[0] + anchor.getWidth() / 2 - arrowStart - arrowW / 2;
        int screenW = c.getResources().getDisplayMetrics().widthPixels;
        x = Math.max(Math.round(8 * d), Math.min(x, screenW - Math.round(224 * d)));
        int y = above ? loc[1] - popupH : loc[1] + anchor.getHeight();
        pw.showAtLocation(anchor.getRootView(), Gravity.NO_GRAVITY, x, y);
    }
}
