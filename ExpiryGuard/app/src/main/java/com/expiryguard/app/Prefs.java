package com.expiryguard.app;

import android.content.Context;
import android.content.SharedPreferences;

public final class Prefs {
    private static final String FILE = "expiryguard_prefs";
    private static final String K_ENABLED = "notifications_enabled";
    private static final String K_WARN = "warn_days";
    private static final String K_HOUR = "check_hour";
    private static final String K_MINUTE = "check_minute"; // absent for older installs: means :00
    private static final String K_USER = "current_user_id";
    private static final String K_CLOUD_UID = "current_cloud_uid";

    public static final int DEFAULT_WARN = 7;
    public static final int MIN_WARN = 1;
    public static final int MAX_WARN = 30;
    public static final int DEFAULT_HOUR = 9;
    public static final int DEFAULT_MINUTE = 0;

    private Prefs() { }

    private static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences(
                CloudAccounts.enabled() ? FILE + "_cloud" : FILE, Context.MODE_PRIVATE);
    }

    private static String accountKey(Context c, String key) { return key + "_" + getUserId(c); }

    private static final String K_PERMISSION_PROMPTED = "notification_permission_prompted";
    /** Whether the app already asked for notification permission on its own (asked once only). */
    public static boolean wasPermissionPrompted(Context c) { return sp(c).getBoolean(K_PERMISSION_PROMPTED, false); }
    public static void setPermissionPrompted(Context c) { sp(c).edit().putBoolean(K_PERMISSION_PROMPTED, true).apply(); }

    public static boolean isEnabled(Context c) { return sp(c).getBoolean(accountKey(c, K_ENABLED), true); }
    public static void setEnabled(Context c, boolean v) {
        if (isLoggedIn(c)) sp(c).edit().putBoolean(accountKey(c, K_ENABLED), v).apply();
    }
    public static int getWarnDays(Context c) { return sp(c).getInt(accountKey(c, K_WARN), DEFAULT_WARN); }
    public static void setWarnDays(Context c, int d) {
        if (isLoggedIn(c)) sp(c).edit().putInt(accountKey(c, K_WARN), Math.max(MIN_WARN, Math.min(MAX_WARN, d))).apply();
    }
    /** Reminder hour (0-23). Existing saved hours are kept as they are. */
    public static int getHour(Context c) {
        int h = sp(c).getInt(accountKey(c, K_HOUR), DEFAULT_HOUR);
        return h >= 0 && h <= 23 ? h : DEFAULT_HOUR;
    }
    /** Reminder minute (0-59); 0 for accounts that only ever saved an hour. */
    public static int getMinute(Context c) {
        int m = sp(c).getInt(accountKey(c, K_MINUTE), DEFAULT_MINUTE);
        return m >= 0 && m <= 59 ? m : DEFAULT_MINUTE;
    }
    /** Saves the daily reminder time for the signed-in account (hour and minute together). */
    public static void setReminderTime(Context c, int hour, int minute) {
        if (!isLoggedIn(c) || hour < 0 || hour > 23 || minute < 0 || minute > 59) return;
        sp(c).edit().putInt(accountKey(c, K_HOUR), hour).putInt(accountKey(c, K_MINUTE), minute).apply();
    }

    // Logged-in account (0 = nobody is logged in)
    public static long getUserId(Context c) {
        if (CloudAccounts.enabled()) {
            com.google.firebase.auth.FirebaseUser user = CloudAccounts.currentUser();
            if (user == null || !user.isEmailVerified()
                    || !user.getUid().equals(sp(c).getString(K_CLOUD_UID, ""))) return 0L;
        }
        return sp(c).getLong(K_USER, 0L);
    }
    public static void setUserId(Context c, long id) {
        if (!CloudAccounts.enabled()) sp(c).edit().putLong(K_USER, id).apply();
    }
    public static void setCloudSession(Context c, long id, String uid) {
        sp(c).edit().putLong(K_USER, id).putString(K_CLOUD_UID, uid).apply();
    }
    public static boolean isLoggedIn(Context c) { return getUserId(c) > 0; }
    public static void logout(Context c) {
        sp(c).edit().remove(K_USER).remove(K_CLOUD_UID).apply();
        if (CloudAccounts.enabled()) CloudAccounts.auth().signOut();
    }
}
