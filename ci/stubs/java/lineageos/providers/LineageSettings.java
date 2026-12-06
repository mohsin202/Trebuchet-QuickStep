package lineageos.providers;

import android.content.ContentResolver;
import android.database.Cursor;
import android.net.Uri;
import android.provider.Settings;

/**
 * Stand-in for the LineageOS SDK class (the real one lives in the ROM). Only what the launcher uses.
 * Reads the real value from the ROM's provider so the ROM's own taskbar setting is honoured.
 */
public final class LineageSettings {
    private LineageSettings() {}

    public static final class System {
        private System() {}
        public static final String ENABLE_TASKBAR = "enable_taskbar";
        public static final String FORCE_SHOW_NAVBAR = "force_show_navbar";

        private static final Uri TABLE = Uri.parse("content://lineagesettings/system");

        /** Reads the real value from the ROM's LineageSettings provider, falling back to def. */
        public static int getInt(ContentResolver cr, String name, int def) {
            Cursor c = null;
            try {
                c = cr.query(TABLE, new String[] {"value"}, "name=?", new String[] {name}, null);
                if (c != null && c.moveToFirst()) {
                    String v = c.getString(0);
                    if (v != null) return Integer.parseInt(v.trim());
                }
            } catch (Throwable ignored) {
            } finally {
                if (c != null) try { c.close(); } catch (Throwable ignored) { }
            }
            return def;
        }
        public static int getIntForUser(ContentResolver cr, String name, int def, int userHandle) {
            return getInt(cr, name, def);
        }
        public static Uri getUriFor(String name) {
            return Uri.parse("content://lineagesettings/system/" + name);
        }
    }
}
