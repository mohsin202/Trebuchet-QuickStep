package com.android.launcher3.desktop;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Process;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileWriter;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.ArrayDeque;
import java.util.Date;

/**
 * Temporary diagnostics: writes crash reports and periodic snapshots of the launcher's own log
 * to files the user can open (Download, Desktop, app files dir).
 */
public final class DiagLog {

    private static final String SNAPSHOT = "launcher_diag.txt";
    private static final String CRASH = "launcher_crash.txt";
    private static final String[] PERMS = {
            "android.permission.STATUS_BAR",
            "android.permission.START_TASKS_FROM_RECENTS",
            "android.permission.CONTROL_REMOTE_APP_TRANSITION_ANIMATIONS",
            "android.permission.STOP_APP_SWITCHES",
            "android.permission.WRITE_SECURE_SETTINGS",
            "android.permission.BROADCAST_CLOSE_SYSTEM_DIALOGS",
            "android.permission.BIND_APPWIDGET",
            "android.permission.MONITOR_INPUT",
            "android.permission.READ_FRAME_BUFFER",
            "android.permission.SET_ORIENTATION",
            "android.permission.MANAGE_ACTIVITY_TASKS",
            "android.permission.REMOVE_TASKS",
            "android.permission.ALLOW_SLIPPERY_TOUCHES",
            "android.permission.MANAGE_ACCESSIBILITY",
            "android.permission.ROTATE_SURFACE_FLINGER",
            "android.permission.SYSTEM_APPLICATION_OVERLAY",
            "android.permission.READ_CONTACTS",
            "android.permission.READ_EXTERNAL_STORAGE",
            "android.permission.WRITE_EXTERNAL_STORAGE",
            "android.permission.MANAGE_EXTERNAL_STORAGE",
    };

    private static boolean sInstalled;

    private DiagLog() { }

    public static synchronized void install(Context c) {
        if (sInstalled || c == null) return;
        sInstalled = true;
        final Context app = c.getApplicationContext() != null ? c.getApplicationContext() : c;
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            try {
                StringWriter sw = new StringWriter();
                e.printStackTrace(new PrintWriter(sw));
                write(app, CRASH, "CRASH in thread " + t.getName() + "\n" + sw
                        + "\n" + report(app));
            } catch (Throwable ignored) { }
            if (prev != null) prev.uncaughtException(t, e);
        });
        // periodic snapshots shortly after process start, to catch silent failures (e.g. taskbar)
        HandlerThread th = new HandlerThread("diaglog");
        th.start();
        final Handler h = new Handler(th.getLooper());
        final long[] delays = {15000, 30000, 60000, 120000, 300000};
        final int[] i = {0};
        h.postDelayed(new Runnable() {
            @Override
            public void run() {
                try {
                    write(app, SNAPSHOT, "SNAPSHOT #" + i[0] + "\n" + report(app));
                } catch (Throwable ignored) { }
                if (++i[0] < delays.length) h.postDelayed(this, delays[i[0]]);
            }
        }, delays[0]);
    }

    private static String report(Context c) {
        StringBuilder sb = new StringBuilder();
        sb.append("time: ").append(new Date()).append('\n');
        sb.append("fingerprint: ").append(Build.FINGERPRINT).append('\n');
        sb.append("sdk: ").append(Build.VERSION.SDK_INT).append(" pid ").append(Process.myPid())
                .append(" uid ").append(Process.myUid()).append('\n');
        try {
            ApplicationInfo ai = c.getApplicationInfo();
            sb.append("app flags: 0x").append(Integer.toHexString(ai.flags))
                    .append(" (system=").append((ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0)
                    .append(") source: ").append(ai.sourceDir).append('\n');
        } catch (Throwable ignored) { }
        sb.append("smallestWidthDp: ")
                .append(c.getResources().getConfiguration().smallestScreenWidthDp).append('\n');
        try {
            sb.append("enable_taskbar setting: ").append(lineageos.providers.LineageSettings
                    .System.getInt(c.getContentResolver(),
                    lineageos.providers.LineageSettings.System.ENABLE_TASKBAR, -99)).append('\n');
        } catch (Throwable t) {
            sb.append("enable_taskbar setting: error ").append(t).append('\n');
        }
        sb.append("\n== permissions ==\n");
        for (String p : PERMS) {
            boolean ok = c.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED;
            sb.append(ok ? "GRANTED " : "denied  ").append(p).append('\n');
        }
        sb.append("\n== own log (last lines) ==\n");
        sb.append(ownLog());
        return sb.toString();
    }

    private static String ownLog() {
        ArrayDeque<String> lines = new ArrayDeque<>();
        try {
            java.lang.Process pr = Runtime.getRuntime().exec(
                    new String[] {"logcat", "-d", "-v", "threadtime"});
            try (BufferedReader r = new BufferedReader(new InputStreamReader(pr.getInputStream()))) {
                String l;
                while ((l = r.readLine()) != null) {
                    lines.addLast(l);
                    if (lines.size() > 3000) lines.removeFirst();
                }
            }
            pr.destroy();
        } catch (Throwable t) {
            return "logcat failed: " + t;
        }
        StringBuilder sb = new StringBuilder();
        for (String l : lines) sb.append(l).append('\n');
        return sb.toString();
    }

    private static void write(Context c, String name, String text) {
        File[] dirs = new File[5];
        try { dirs[0] = Environment.getExternalStoragePublicDirectory(
                Environment.DIRECTORY_DOWNLOADS); } catch (Throwable ignored) { }
        try { dirs[1] = DesktopFiles.root(c); } catch (Throwable ignored) { }
        try { dirs[2] = c.getExternalFilesDir(null); } catch (Throwable ignored) { }
        try { dirs[3] = c.getFilesDir(); } catch (Throwable ignored) { }
        try { dirs[4] = new File(Environment.getExternalStorageDirectory(), "Trebuchet_log"); } catch (Throwable ignored) { }
        for (File d : dirs) {
            if (d == null) continue;
            try {
                d.mkdirs();
                try (FileWriter w = new FileWriter(new File(d, name))) { w.write(text); }
            } catch (Throwable ignored) { }
        }
    }
}
