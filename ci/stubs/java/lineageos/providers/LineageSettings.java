package lineageos.providers;

import android.content.ContentResolver;
import android.net.Uri;
import android.provider.Settings;

/**
 * Stand-in for the LineageOS SDK class (the real one lives in the ROM). Only what the launcher uses.
 * The taskbar is switched on everywhere (on a ROM the real setting would only default to "on" for tablets).
 */
public final class LineageSettings {
    private LineageSettings() {}

    public static final class System {
        private System() {}
        public static final String ENABLE_TASKBAR = "enable_taskbar";
        public static final String FORCE_SHOW_NAVBAR = "force_show_navbar";

        public static int getInt(ContentResolver cr, String name, int def) {
            return def;
        }
        public static int getIntForUser(ContentResolver cr, String name, int def, int userHandle) {
            return def;
        }
        public static Uri getUriFor(String name) {
            return Uri.parse("content://lineagesettings/system/" + name);
        }
    }
}
