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

    private FrameLayout build(List<AppInfo> apps) {
        final Context ctx = mContext;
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
        root.setBackgroundColor(0x99000000);
        root.setOnClickListener(v -> hide());

        int w = ctx.getResources().getDisplayMetrics().widthPixels;
        int cell = dp(84);
        int span = Math.max(3, Math.min(8, w / cell));

        LinearLayout panel = new LinearLayout(ctx);
        panel.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF2202124);
        bg.setCornerRadius(dp(24));
        panel.setBackground(bg);
        panel.setPadding(dp(8), dp(12), dp(8), dp(8));
        panel.setClickable(true);

        RecyclerView rv = new RecyclerView(ctx);
        rv.setLayoutManager(new GridLayoutManager(ctx, span));
        rv.setClipToPadding(false);
        rv.setAdapter(new Adapter(apps));
        panel.addView(rv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        plp.setMargins(dp(8), dp(36), dp(8), dp(64));
        root.addView(panel, plp);
        root.setFocusableInTouchMode(true);
        root.requestFocus();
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
        private final List<AppInfo> mApps;

        Adapter(List<AppInfo> apps) {
            mApps = apps;
        }

        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int type) {
            LinearLayout cell = new LinearLayout(mContext);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            cell.setPadding(dp(2), dp(8), dp(2), dp(8));
            ImageView iv = new ImageView(mContext);
            iv.setId(android.R.id.icon);
            cell.addView(iv, new LinearLayout.LayoutParams(dp(48), dp(48)));
            TextView tv = new TextView(mContext);
            tv.setId(android.R.id.title);
            tv.setTextColor(Color.WHITE);
            tv.setTextSize(11);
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
