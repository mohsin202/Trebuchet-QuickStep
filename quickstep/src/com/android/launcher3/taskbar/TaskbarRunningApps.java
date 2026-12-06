package com.android.launcher3.taskbar;

import android.app.ActivityManager.RunningTaskInfo;
import android.os.Handler;
import android.os.Looper;

import com.android.quickstep.RecentsModel;
import com.android.quickstep.util.GroupTask;
import com.android.systemui.shared.recents.model.Task;
import com.android.systemui.shared.system.ActivityManagerWrapper;
import com.android.systemui.shared.system.TaskStackChangeListener;
import com.android.systemui.shared.system.TaskStackChangeListeners;

import java.util.ArrayList;

/**
 * Keeps the taskbar informed about which apps are currently open (in the recents list) and which
 * one is in front, so it can show them next to the pinned apps.
 */
public class TaskbarRunningApps {

    private static final long DELAY_MS = 120;

    private final TaskbarActivityContext mContext;
    private final TaskbarView mView;
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final ArrayList<String> mOrder = new ArrayList<>();
    private boolean mStarted = false;

    private final TaskStackChangeListener mListener = new TaskStackChangeListener() {
        @Override
        public void onTaskStackChanged() {
            schedule();
        }

        @Override
        public void onTaskRemoved(int taskId) {
            schedule();
        }

        @Override
        public void onTaskCreated(int taskId, android.content.ComponentName componentName) {
            schedule();
        }

        @Override
        public void onRecentTaskListUpdated() {
            schedule();
        }
    };

    private final Runnable mRefresh = this::refreshNow;

    public TaskbarRunningApps(TaskbarActivityContext context, TaskbarView view) {
        mContext = context;
        mView = view;
    }

    public void start() {
        if (mStarted) return;
        mStarted = true;
        TaskStackChangeListeners.getInstance().registerTaskStackListener(mListener);
        schedule();
    }

    public void stop() {
        if (!mStarted) return;
        mStarted = false;
        TaskStackChangeListeners.getInstance().unregisterTaskStackListener(mListener);
        mHandler.removeCallbacks(mRefresh);
    }

    private void schedule() {
        mHandler.removeCallbacks(mRefresh);
        mHandler.postDelayed(mRefresh, DELAY_MS);
    }

    private boolean ignore(String pkg) {
        return pkg == null || pkg.equals(mContext.getPackageName())
                || pkg.equals("com.android.systemui");
    }

    private void refreshNow() {
        if (!mStarted) return;
        RecentsModel.INSTANCE.get(mContext).getTasks(groups -> {
            if (!mStarted) return;
            ArrayList<String> now = new ArrayList<>();
            for (GroupTask g : groups) {
                add(now, g.task1);
                if (g.task2 != null) add(now, g.task2);
            }
            // keep a stable order: existing ones stay where they are, new ones go to the end
            ArrayList<String> ordered = new ArrayList<>();
            for (String p : mOrder) {
                if (now.contains(p)) ordered.add(p);
            }
            for (String p : now) {
                if (!ordered.contains(p)) ordered.add(p);
            }
            mOrder.clear();
            mOrder.addAll(ordered);

            String active = null;
            try {
                RunningTaskInfo rt = ActivityManagerWrapper.getInstance().getRunningTask();
                if (rt != null && rt.baseIntent != null && rt.baseIntent.getComponent() != null) {
                    String p = rt.baseIntent.getComponent().getPackageName();
                    if (!ignore(p)) active = p;
                }
            } catch (Throwable ignored) {
                // leave the active app unmarked
            }
            mView.setRunningApps(new ArrayList<>(ordered), active);
        });
    }

    private void add(ArrayList<String> out, Task t) {
        if (t == null || t.key == null) return;
        String pkg = t.key.getPackageName();
        if (!ignore(pkg) && !out.contains(pkg)) out.add(pkg);
    }
}
