package com.android.systemui.shared.system;

import android.util.StatsEvent;

/** Stand-in for the generated statsd class: logging is simply dropped. */
public final class SysUiStatsLog {
    private SysUiStatsLog() {}

    public static final int LAUNCHER_EVENT = 19;
    public static final int LAUNCHER_SNAPSHOT = 262;
    public static final int LAUNCHER_LAYOUT_SNAPSHOT = 10062;
    public static final int LAUNCHER_UICHANGED__ACTION__DEFAULT_ACTION = 0;
    public static final int LAUNCHER_UICHANGED__DST_STATE__HOME = 1;
    public static final int LAUNCHER_UICHANGED__DST_STATE__BACKGROUND = 2;
    public static final int LAUNCHER_UICHANGED__DST_STATE__OVERVIEW = 3;
    public static final int LAUNCHER_UICHANGED__DST_STATE__ALLAPPS = 4;

    public static void write(int code, Object... args) { }

    public static StatsEvent buildStatsEvent(int code, Object... args) {
        return StatsEvent.newBuilder().setAtomId(code).usePooledBuffer().build();
    }
}
