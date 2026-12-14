package com.expiryguard.app;

import android.Manifest;
import android.app.AlarmManager;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;

public final class NotificationHelper {
    public static final String CHANNEL_ID = "expiry_reminders";
    private static final int NOTIF_ID = 1001;
    private static final int TEST_NOTIF_ID = 1002; // separate, so a test never replaces a real reminder
    private static final int ALARM_CODE = 2001;
    /** Returned by checkAndNotify when the product list could not be read. */
    public static final int CHECK_FAILED = -1;

    private NotificationHelper() { }

    /**
     * Creates the reminder channel with high importance, so reminders can appear as heads-up
     * (pop-up) notifications. Android keeps the importance of an existing channel, so on
     * installs that already have it, this only refreshes the name and description and never
     * overrides the user's choice.
     */
    public static void ensureChannel(Context c) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(CHANNEL_ID,
                    c.getString(R.string.channel_name), NotificationManager.IMPORTANCE_HIGH);
            ch.setDescription(c.getString(R.string.channel_desc));
            c.getSystemService(NotificationManager.class).createNotificationChannel(ch);
        }
    }

    public static boolean hasPermission(Context c) {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
                || ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED;
    }

    /**
     * True if Android will actually show this app's reminders: the runtime permission is granted
     * (Android 13+), notifications are not blocked for the app, and the reminder channel is not off.
     */
    public static boolean canPost(Context c) {
        if (!hasPermission(c)) return false;
        try {
            if (!NotificationManagerCompat.from(c).areNotificationsEnabled()) return false;
            NotificationManager nm = c.getSystemService(NotificationManager.class);
            NotificationChannel ch = nm == null ? null : nm.getNotificationChannel(CHANNEL_ID);
            return ch == null || ch.getImportance() != NotificationManager.IMPORTANCE_NONE;
        } catch (RuntimeException e) {
            return true; // unknown: do not show a misleading warning
        }
    }

    /**
     * Looks for expired / expiring-soon products and posts one notification.
     * @return number of products that need attention (0 = nothing posted),
     *         or CHECK_FAILED if the products could not be read
     */
    public static int checkAndNotify(Context c) {
        if (!Prefs.isLoggedIn(c)) return 0;
        List<Product> all;
        try (DatabaseHelper db = new DatabaseHelper(c)) {
            all = db.getAllProducts();
        } catch (RuntimeException e) {
            // Runs from the daily alarm too: never crash in the background.
            android.util.Log.e("NotificationHelper", "Unable to read products for reminder", e);
            return CHECK_FAILED;
        }
        int warn = Prefs.getWarnDays(c);
        List<Product> urgent = new ArrayList<>();
        for (Product p : all) {
            if (ExpiryUtils.daysLeft(p) <= warn) urgent.add(p);
        }
        if (urgent.isEmpty()) return 0;

        // Most urgent first (most overdue / soonest)
        Collections.sort(urgent, (a, b) -> Integer.compare(ExpiryUtils.daysLeft(a), ExpiryUtils.daysLeft(b)));

        if (!hasPermission(c)) return urgent.size();
        ensureChannel(c);

        int n = urgent.size();
        String title = n == 1 ? c.getString(R.string.notif_one) : c.getString(R.string.notif_many, n);

        NotificationCompat.InboxStyle style = new NotificationCompat.InboxStyle().setBigContentTitle(title);
        StringBuilder summary = new StringBuilder();
        int shown = Math.min(3, n);
        for (int i = 0; i < shown; i++) {
            Product p = urgent.get(i);
            String line = ExpiryUtils.notifLine(p, ExpiryUtils.daysLeft(p));
            style.addLine(line);
            if (i > 0) summary.append(", ");
            summary.append(line);
        }
        if (n > 3) style.addLine(c.getString(R.string.notif_more, n - 3));

        Intent open = new Intent(c, MainActivity.class)
                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(c, 0, open,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

        NotificationCompat.Builder b = new NotificationCompat.Builder(c, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentText(ExpiryUtils.notifLine(urgent.get(0), ExpiryUtils.daysLeft(urgent.get(0))))
                .setStyle(style)
                .setContentIntent(pi)
                .setAutoCancel(true)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setPriority(NotificationCompat.PRIORITY_HIGH); // heads-up where the channel allows it

        try {
            NotificationManagerCompat.from(c).notify(NOTIF_ID, b.build());
        } catch (SecurityException ignored) { }
        return n;
    }

    /**
     * Posts a fixed test message on the reminder channel, whatever the product list contains.
     * Does not read products and does not touch the daily schedule.
     * @return false if Android does not allow the notification to be shown
     */
    public static boolean sendTest(Context c) {
        if (!canPost(c)) return false;
        ensureChannel(c);
        Intent open = new Intent(c, MainActivity.class)
                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(c, 1, open,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        NotificationCompat.Builder b = new NotificationCompat.Builder(c, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(c.getString(R.string.test_notif_title))
                .setContentText(c.getString(R.string.test_notif_text))
                .setContentIntent(pi)
                .setAutoCancel(true)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setPriority(NotificationCompat.PRIORITY_HIGH); // heads-up where the channel allows it
        try {
            NotificationManagerCompat.from(c).notify(TEST_NOTIF_ID, b.build());
            return true;
        } catch (SecurityException e) {
            return false;
        }
    }

    /** "HH:mm", e.g. 07:05 or 18:30. */
    public static String formatTime(int hour, int minute) {
        return String.format(java.util.Locale.ROOT, "%02d:%02d", hour, minute);
    }

    /**
     * Cancels any pending reminder and schedules the next one at the chosen hour and minute:
     * later today if that time has not passed yet, otherwise tomorrow. The receiver calls this
     * again after each reminder and after a device restart.
     */
    public static void scheduleDaily(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        PendingIntent pi = alarmIntent(c);
        if (am == null) return;
        am.cancel(pi);
        if (!Prefs.isLoggedIn(c) || !Prefs.isEnabled(c)) return;

        Calendar t = Calendar.getInstance();
        t.set(Calendar.HOUR_OF_DAY, Prefs.getHour(c));
        t.set(Calendar.MINUTE, Prefs.getMinute(c));
        t.set(Calendar.SECOND, 0);
        t.set(Calendar.MILLISECOND, 0);
        if (t.getTimeInMillis() <= System.currentTimeMillis()) t.add(Calendar.DAY_OF_YEAR, 1);
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t.getTimeInMillis(), pi);
    }

    public static void cancelDaily(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am != null) am.cancel(alarmIntent(c));
    }

    public static void clearPosted(Context c) {
        NotificationManagerCompat.from(c).cancel(NOTIF_ID);
        NotificationManagerCompat.from(c).cancel(TEST_NOTIF_ID);
    }

    private static PendingIntent alarmIntent(Context c) {
        Intent i = new Intent(c, ExpiryReceiver.class);
        return PendingIntent.getBroadcast(c, ALARM_CODE, i,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }
}
