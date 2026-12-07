package com.android.launcher3.taskbar;

import android.content.Context;
import android.content.Intent;
import android.content.pm.LauncherApps;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Process;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.android.launcher3.model.data.AppInfo;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Taskbar app drawer, modelled on the Android 15/16 TaskbarAllAppsController: owns an overlay
 * window that is shown/hidden with {@link #toggle}. It is self-contained (does not depend on the
 * Launcher activity being alive), so the taskbar's all-apps button works over any app.
 */
public class TaskbarAllAppsController {
    private static final String TAG = "TaskbarAllApps";

    private final TaskbarActivityContext mContext;
    private final WindowManager mWm;
    private FrameLayout mRoot;
    private boolean mShown;
    private int mTextColor = Color.BLACK;

    public TaskbarAllAppsController(TaskbarActivityContext context) {
        mContext = context;
        mWm = context.getSystemService(WindowManager.class);
    }

    public boolean isShown() {
        return mShown;
    }

    public void toggle(AppInfo[] apps) {
        if (mShown) {
            hide();
        } else {
            show(apps);
        }
    }

    public void show(AppInfo[] apps) {
        if (mShown) return;
        try {
            List<AppInfo> list = new ArrayList<>(Arrays.asList(apps));
            final Collator c = Collator.getInstance();
            list.sort((a, b) -> c.compare(String.valueOf(a.title), String.valueOf(b.title)));
            mRoot = build(list);
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.TYPE_NAVIGATION_BAR_PANEL,
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                            | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                            | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                    PixelFormat.TRANSLUCENT);
            lp.setTitle("TaskbarAllApps");
            lp.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE;
            lp.gravity = Gravity.TOP | Gravity.START;
            lp.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
            mWm.addView(mRoot, lp);
            mShown = true;
        } catch (Throwable t) {
            Log.e(TAG, "show failed", t);
            mShown = false;
            mRoot = null;
        }
    }

    public void hide() {
        if (mRoot != null) {
            try {
                mWm.removeViewImmediate(mRoot);
            } catch (Throwable t) {
                Log.e(TAG, "hide failed", t);
            }
        }
        mRoot = null;
        mShown = false;
    }

    public void onDestroy() {
        hide();
    }

    private int dp(float v) {
        return Math.round(v * mContext.getResources().getDisplayMetrics().density);
    }

    private boolean isNight() {
        return (mContext.getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
    }

    private FrameLayout build(List<AppInfo> apps) {
        final Context ctx = mContext;
        final boolean night = isNight();
        final int panelColor = night ? 0xFF202124 : 0xFFF1F1F6;
        final int searchColor = night ? 0xFF3C4043 : 0xFFE0E0EC;
        mTextColor = night ? 0xFFE8EAED : 0xFF202124;
        final int hintColor = night ? 0xFFBDC1C6 : 0xFF444746;

        FrameLayout root = new FrameLayout(ctx) {
            @Override
            public boolean dispatchKeyEvent(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.KEYCODE_BACK) {
                    if (e.getAction() == KeyEvent.ACTION_UP) hide();
                    return true;
                }
                return super.dispatchKeyEvent(e);
            }
        };
        root.setBackgroundColor(0x40000000);
        root.setOnClickListener(v -> hide());

        int w = ctx.getResources().getDisplayMetrics().widthPixels;
        int span = Math.max(3, Math.min(8, w / dp(78)));

        LinearLayout panel = new LinearLayout(ctx);
        panel.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(panelColor);
        float r = dp(28);
        bg.setCornerRadii(new float[] {r, r, r, r, r, r, r, r});
        panel.setBackground(bg);
        panel.setPadding(dp(8), dp(8), dp(8), dp(8));
        panel.setClickable(true);

        // search bar, like the stock app drawer
        LinearLayout search = new LinearLayout(ctx);
        search.setOrientation(LinearLayout.HORIZONTAL);
        search.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable sbg = new GradientDrawable();
        sbg.setColor(searchColor);
        sbg.setCornerRadius(dp(28));
        search.setBackground(sbg);
        search.setPadding(dp(16), 0, dp(16), 0);
        ImageView icon = new ImageView(ctx);
        icon.setImageResource(android.R.drawable.ic_menu_search);
        icon.setColorFilter(hintColor);
        search.addView(icon, new LinearLayout.LayoutParams(dp(24), dp(24)));
        EditText et = new EditText(ctx);
        et.setHint("Search apps");
        et.setHintTextColor(hintColor);
        et.setTextColor(mTextColor);
        et.setTextSize(18);
        et.setSingleLine(true);
        et.setBackground(null);
        et.setPadding(dp(16), 0, 0, 0);
        et.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        search.addView(et, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(56));
        slp.setMargins(dp(4), dp(8), dp(4), dp(8));
        panel.addView(search, slp);

        RecyclerView rv = new RecyclerView(ctx);
        rv.setLayoutManager(new GridLayoutManager(ctx, span));
        final Adapter adapter = new Adapter(apps);
        rv.setAdapter(adapter);
        rv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        panel.addView(rv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        et.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence c, int a, int b, int d) { }
            @Override public void onTextChanged(CharSequence c, int a, int b, int d) { }
            @Override public void afterTextChanged(Editable e) {
                adapter.filter(e.toString());
            }
        });
        et.setOnEditorActionListener((v, action, ev) -> {
            if (adapter.getItemCount() > 0) launch(adapter.first());
            return true;
        });

        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        plp.setMargins(0, dp(40), 0, dp(62));
        root.addView(panel, plp);
        return root;
    }

    private void launch(AppInfo app) {
        hide();
        try {
            if (app.user == null || app.user.equals(Process.myUserHandle())) {
                Intent i = new Intent(app.getIntent()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                mContext.startActivity(i);
            } else {
                mContext.getSystemService(LauncherApps.class).startMainActivity(
                        app.componentName, app.user, null, null);
            }
        } catch (Throwable t) {
            Log.e(TAG, "launch failed " + app.componentName, t);
        }
    }

    private class Adapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        private final List<AppInfo> mAll;
        private List<AppInfo> mApps;

        Adapter(List<AppInfo> apps) {
            mAll = apps;
            mApps = apps;
        }

        AppInfo first() {
            return mApps.get(0);
        }

        void filter(String q) {
            q = q.trim().toLowerCase();
            if (q.isEmpty()) {
                mApps = mAll;
            } else {
                List<AppInfo> out = new ArrayList<>();
                for (AppInfo a : mAll) {
                    if (String.valueOf(a.title).toLowerCase().contains(q)) out.add(a);
                }
                mApps = out;
            }
            notifyDataSetChanged();
        }

        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int type) {
            LinearLayout cell = new LinearLayout(mContext);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            cell.setPadding(dp(2), dp(14), dp(2), dp(14));
            ImageView iv = new ImageView(mContext);
            iv.setId(android.R.id.icon);
            cell.addView(iv, new LinearLayout.LayoutParams(dp(48), dp(48)));
            TextView tv = new TextView(mContext);
            tv.setId(android.R.id.title);
            tv.setTextColor(mTextColor);
            tv.setTextSize(12);
            tv.setMaxLines(1);
            tv.setEllipsize(android.text.TextUtils.TruncateAt.END);
            tv.setGravity(Gravity.CENTER);
            tv.setPadding(0, dp(4), 0, 0);
            cell.addView(tv, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            cell.setBackground(new ColorDrawable(Color.TRANSPARENT));
            return new RecyclerView.ViewHolder(cell) { };
        }

        @Override
        public void onBindViewHolder(RecyclerView.ViewHolder h, int pos) {
            AppInfo app = mApps.get(pos);
            ((ImageView) h.itemView.findViewById(android.R.id.icon))
                    .setImageDrawable(app.newIcon(mContext));
            ((TextView) h.itemView.findViewById(android.R.id.title)).setText(app.title);
            h.itemView.setOnClickListener(v -> launch(app));
        }

        @Override
        public int getItemCount() {
            return mApps.size();
        }
    }
}
