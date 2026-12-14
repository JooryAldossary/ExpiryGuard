package com.expiryguard.app;

import android.Manifest;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.switchmaterial.SwitchMaterial;
import com.google.android.material.timepicker.MaterialTimePicker;
import com.google.android.material.timepicker.TimeFormat;

public class SettingsFragment extends Fragment {
    private static final String TIME_PICKER_TAG = "reminder_time_picker";

    private SwitchMaterial sw;
    private TextView tvStatus, tvDays;
    private ImageButton btnMinus, btnPlus;
    private MaterialButton btnTime, btnTest;
    private View rowTime, rowWarn, daysValue;
    private static final float DISABLED_ALPHA = 0.38f; // Material disabled-content opacity
    private boolean runTestAfterPermission = false;
    private boolean updatingSwitch;      // true while the code (not the user) sets the switch
    private boolean requestInFlight;     // one permission request at a time
    private boolean requestFromSwitch;   // the request was started by turning the switch on
    private long requestStartedAt;
    private boolean enableOnReturn;      // the user went to Android settings to allow notifications
    private boolean testAfterEnable;     // "Enable notifications" from the test dialog: send one test once on
    private androidx.appcompat.app.AlertDialog offDialog; // the "Notifications are off" dialog, if shown
    private androidx.appcompat.app.AlertDialog nameDialog; // the "Edit name" dialog, if shown
    private boolean savingName;          // one name update at a time
    private long accountId;              // account shown on this screen

    private final ActivityResultLauncher<String> permissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
                if (!isAdded()) return;
                boolean fromSwitch = requestFromSwitch;
                boolean runTestNow = runTestAfterPermission;
                requestInFlight = false;
                requestFromSwitch = false;
                runTestAfterPermission = false;
                sw.setEnabled(true);
                if (granted && NotificationHelper.canPost(requireContext())) {
                    if (fromSwitch) enableNotifications();
                    else if (runTestNow) runTest();
                    else syncSwitch();
                    return;
                }
                syncSwitch(); // stays OFF
                testAfterEnable = false; // no test unless notifications really end up on
                // Android answers at once, without showing its dialog, when it will not ask again
                // (or when notifications are blocked in another way): offer Android settings.
                boolean dialogNotShown = SystemClock.elapsedRealtime() - requestStartedAt < 600
                        && !shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS);
                if (granted || dialogNotShown) showSettingsGuidance();
                else toast(getString(R.string.msg_notifications_blocked)); // "Don't allow" or dismissed
            });

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle state) {
        return inflater.inflate(R.layout.fragment_settings, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View v, @Nullable Bundle state) {
        super.onViewCreated(v, state);
        sw = v.findViewById(R.id.switchNotifications);
        tvStatus = v.findViewById(R.id.tvNotifStatus);
        tvDays = v.findViewById(R.id.tvDays);
        btnMinus = v.findViewById(R.id.btnDaysMinus);
        btnPlus = v.findViewById(R.id.btnDaysPlus);
        btnTime = v.findViewById(R.id.btnReminderTime);
        btnTest = v.findViewById(R.id.btnTestNotification);
        rowTime = v.findViewById(R.id.rowReminderTime);
        daysValue = v.findViewById(R.id.daysValue);
        rowWarn = v.findViewById(R.id.rowWarnDays);
        if (state != null) { // survive rotation while the permission dialog is open
            requestInFlight = state.getBoolean("perm_in_flight");
            requestFromSwitch = state.getBoolean("perm_from_switch");
            runTestAfterPermission = state.getBoolean("perm_run_test");
            requestStartedAt = state.getLong("perm_started_at");
            enableOnReturn = state.getBoolean("enable_on_return");
            testAfterEnable = state.getBoolean("test_after_enable");
        }

        // account + log out
        accountId = Prefs.getUserId(requireContext());
        renderAccount();
        syncCloudName(false);  // Firebase keeps the cloud name; repair a stale local copy at once
        syncCloudName(true);   // and pick up a change made on another device when online
        v.findViewById(R.id.btnEditName).setOnClickListener(x -> showEditNameDialog());
        v.findViewById(R.id.btnLogout).setOnClickListener(x -> {
            NotificationHelper.cancelDaily(requireContext());
            NotificationHelper.clearPosted(requireContext());
            Prefs.logout(requireContext());
            Intent i = new Intent(requireContext(), LoginActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(i);
        });

        // switch: ON only when the account wants reminders AND Android allows them
        syncSwitch();
        sw.setEnabled(!requestInFlight);
        sw.setOnCheckedChangeListener((b, on) -> {
            if (updatingSwitch) return;
            if (!on) {
                Prefs.setEnabled(requireContext(), false);
                NotificationHelper.cancelDaily(requireContext());
                syncSwitch();
                toast(getString(R.string.notifications_off));
                return;
            }
            attemptEnable();
        });

        // stepper
        renderDays();
        btnMinus.setOnClickListener(x -> changeDays(-1));
        btnPlus.setOnClickListener(x -> changeDays(+1));
        daysValue.setOnClickListener(x -> showDaysPicker());

        // daily reminder time
        renderTime();
        btnTime.setOnClickListener(x -> showTimePicker());
        // After a rotation the picker is restored by the system, but its listener is not.
        Fragment open = getChildFragmentManager().findFragmentByTag(TIME_PICKER_TAG);
        if (open instanceof MaterialTimePicker) attachTimeListener((MaterialTimePicker) open);

        v.findViewById(R.id.btnTestNotification).setOnClickListener(x -> runTest());
    }

    @Override
    public void onResume() {
        super.onResume();
        if (sw == null) return;
        // Back from Android settings (or anywhere else): read the real state again.
        if (enableOnReturn) {
            enableOnReturn = false;
            if (NotificationHelper.canPost(requireContext())) { enableNotifications(); return; }
        }
        // Keep a pending test while Android's permission dialog is answering; its result decides.
        if (!requestInFlight) testAfterEnable = false;
        syncSwitch();
    }

    @Override
    public void onDestroyView() {
        if (nameDialog != null) nameDialog.dismiss();
        nameDialog = null;
        savingName = false;
        super.onDestroyView();
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle out) {
        super.onSaveInstanceState(out);
        out.putBoolean("perm_in_flight", requestInFlight);
        out.putBoolean("perm_from_switch", requestFromSwitch);
        out.putBoolean("perm_run_test", runTestAfterPermission);
        out.putLong("perm_started_at", requestStartedAt);
        out.putBoolean("enable_on_return", enableOnReturn);
        out.putBoolean("test_after_enable", testAfterEnable);
    }

    /** Sets the switch from the saved preference and Android's actual state, without side effects. */
    private void syncSwitch() {
        if (!isAdded()) return;
        updatingSwitch = true;
        sw.setChecked(Prefs.isEnabled(requireContext()) && NotificationHelper.canPost(requireContext()));
        updatingSwitch = false;
        renderStatus();
    }

    /**
     * The user asked to turn reminders on (switch, or "Enable notifications" in the test dialog).
     * Turns them on now if Android allows it; otherwise shows Android's permission dialog when
     * Android will still show it, or offers Android settings.
     */
    private void attemptEnable() {
        if (NotificationHelper.canPost(requireContext())) {
            enableNotifications();
            return;
        }
        syncSwitch(); // stays OFF until Android allows notifications
        if (requestInFlight) return;
        if (Build.VERSION.SDK_INT >= 33 && !NotificationHelper.hasPermission(requireContext())) {
            requestPermission(true); // native dialog; the result decides
        } else {
            showSettingsGuidance(); // no runtime request possible (older Android, app or channel off)
        }
    }

    /** The user turned reminders on and Android allows them. */
    private void enableNotifications() {
        Prefs.setEnabled(requireContext(), true);
        NotificationHelper.scheduleDaily(requireContext());
        syncSwitch();
        toast(getString(R.string.notifications_on));
        if (testAfterEnable) {
            testAfterEnable = false; // exactly one test per request
            sendTestNow();
        }
    }

    /** Explains that notifications must be allowed in Android settings and offers to open them. */
    private void showSettingsGuidance() {
        if (!isAdded()) return;
        new androidx.appcompat.app.AlertDialog.Builder(requireContext())
                .setTitle(R.string.notif_settings_title)
                .setMessage(R.string.notif_settings_message)
                .setNegativeButton(R.string.cancel, (d, w) -> testAfterEnable = false)
                .setOnCancelListener(d -> { if (!enableOnReturn) testAfterEnable = false; })
                .setPositiveButton(R.string.open_settings, (d, w) -> {
                    enableOnReturn = true;
                    openNotificationSettings();
                })
                .show();
    }

    private void openNotificationSettings() {
        String pkg = requireContext().getPackageName();
        // App notifications allowed but the reminder channel turned off: open that channel.
        boolean channelOnly = NotificationHelper.hasPermission(requireContext())
                && androidx.core.app.NotificationManagerCompat.from(requireContext()).areNotificationsEnabled();
        Intent i = channelOnly
                ? new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_CHANNEL_ID, NotificationHelper.CHANNEL_ID)
                : new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
        i.putExtra(Settings.EXTRA_APP_PACKAGE, pkg);
        try {
            startActivity(i);
        } catch (RuntimeException e) {
            try {
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        android.net.Uri.fromParts("package", pkg, null)));
            } catch (RuntimeException ignored) {
                enableOnReturn = false;
                toast(getString(R.string.msg_notifications_blocked));
            }
        }
    }

    /** Status line: on, off, or blocked by Android while the account still wants reminders. */
    private void renderStatus() {
        if (!isAdded()) return;
        boolean on = sw.isChecked();
        // Warning days and reminder time can be changed only while notifications are on.
        // Their saved values are kept, and Home keeps using the saved warning days.
        btnTime.setEnabled(on);
        rowTime.setAlpha(on ? 1f : DISABLED_ALPHA);
        rowWarn.setAlpha(on ? 1f : DISABLED_ALPHA);
        renderDays();
        // The test button stays clickable: when off, it explains and offers to turn reminders on.
        boolean blocked = !on && Prefs.isEnabled(requireContext()) && !NotificationHelper.canPost(requireContext());
        tvStatus.setText(on ? R.string.notifications_on
                : blocked ? R.string.msg_notifications_blocked : R.string.notifications_off);
        tvStatus.setTextColor(ContextCompat.getColor(requireContext(),
                on ? R.color.primary_dark : blocked ? R.color.expired_text : R.color.text_muted));
    }

    private void renderTime() {
        String time = NotificationHelper.formatTime(Prefs.getHour(requireContext()), Prefs.getMinute(requireContext()));
        btnTime.setText(time);
        btnTime.setContentDescription(getString(R.string.time_picker_desc, time));
    }

    private void showTimePicker() {
        if (!sw.isChecked()) return; // disabled while notifications are off
        if (getChildFragmentManager().findFragmentByTag(TIME_PICKER_TAG) != null) return; // already open
        MaterialTimePicker picker = new MaterialTimePicker.Builder()
                .setTimeFormat(TimeFormat.CLOCK_24H)
                .setHour(Prefs.getHour(requireContext()))
                .setMinute(Prefs.getMinute(requireContext()))
                .setTitleText(R.string.time_title)
                .build();
        attachTimeListener(picker);
        picker.show(getChildFragmentManager(), TIME_PICKER_TAG);
    }

    /** Only OK saves. Cancel, Back or tapping outside leaves the saved time and alarm unchanged. */
    private void attachTimeListener(MaterialTimePicker picker) {
        picker.addOnPositiveButtonClickListener(x -> {
            if (!isAdded()) return;
            Prefs.setReminderTime(requireContext(), picker.getHour(), picker.getMinute());
            NotificationHelper.scheduleDaily(requireContext()); // cancels the old alarm first
            renderTime();
            toast(getString(R.string.msg_check_set,
                    NotificationHelper.formatTime(Prefs.getHour(requireContext()), Prefs.getMinute(requireContext()))));
        });
    }

    private void renderDays() {
        int d = Prefs.getWarnDays(requireContext());
        tvDays.setText(String.valueOf(d));
        daysValue.setContentDescription(getString(R.string.days_picker_desc, d));
        boolean on = sw.isChecked(); // off: the steppers and the picker are disabled
        btnMinus.setEnabled(on && d > Prefs.MIN_WARN);
        btnMinus.setAlpha(d > Prefs.MIN_WARN ? 1f : 0.4f);
        btnPlus.setEnabled(on && d < Prefs.MAX_WARN);
        btnPlus.setAlpha(d < Prefs.MAX_WARN ? 1f : 0.4f);
        daysValue.setEnabled(on);
    }

    /** Pick 1-30 days directly. Only OK saves; Cancel or Back keeps the saved value. */
    private void showDaysPicker() {
        if (!sw.isChecked()) return; // disabled while notifications are off
        android.widget.NumberPicker picker = new android.widget.NumberPicker(requireContext());
        picker.setMinValue(Prefs.MIN_WARN);
        picker.setMaxValue(Prefs.MAX_WARN);
        picker.setValue(Prefs.getWarnDays(requireContext()));
        picker.setWrapSelectorWheel(false);
        new androidx.appcompat.app.AlertDialog.Builder(requireContext())
                .setTitle(R.string.warn_title)
                .setView(picker)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.ok, (d, w) -> {
                    picker.clearFocus(); // commits a value typed with the keyboard
                    if (!isAdded()) return;
                    Prefs.setWarnDays(requireContext(), picker.getValue());
                    renderDays();
                })
                .show();
    }

    private void changeDays(int delta) {
        if (!sw.isChecked()) return; // disabled while notifications are off
        Prefs.setWarnDays(requireContext(), Prefs.getWarnDays(requireContext()) + delta);
        renderDays();
    }

    private void requestPermission(boolean fromSwitch) {
        if (Build.VERSION.SDK_INT < 33 || requestInFlight) return;
        requestInFlight = true;
        requestFromSwitch = fromSwitch;
        requestStartedAt = SystemClock.elapsedRealtime();
        sw.setEnabled(false); // no second request while Android's dialog is open
        permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS);
    }

    private void runTest() {
        if (requestInFlight) return;
        if (!sw.isChecked()) { // off (by choice or blocked by Android): never send a test
            showNotificationsOffDialog();
            return;
        }
        if (!NotificationHelper.hasPermission(requireContext()) && Build.VERSION.SDK_INT >= 33) {
            runTestAfterPermission = true;
            requestPermission(false);
            return;
        }
        if (!NotificationHelper.canPost(requireContext())) {
            toast(getString(R.string.msg_notifications_blocked));
            renderStatus();
            return;
        }
        sendTestNow();
    }

    /** A dedicated message: independent of products, and the daily schedule is untouched. */
    private void sendTestNow() {
        if (!NotificationHelper.sendTest(requireContext())) {
            toast(getString(R.string.msg_notifications_blocked));
            renderStatus();
        }
    }

    /** Shown when the test button is tapped while notifications are off. */
    private void showNotificationsOffDialog() {
        if (offDialog != null && offDialog.isShowing()) return; // one dialog at a time
        offDialog = new androidx.appcompat.app.AlertDialog.Builder(requireContext())
                .setTitle(R.string.test_off_title)
                .setMessage(R.string.test_off_message)
                .setNegativeButton(R.string.cancel, null) // nothing changes
                .setPositiveButton(R.string.enable_notifications, (d, w) -> {
                    if (!isAdded() || requestInFlight) return;
                    testAfterEnable = true;
                    attemptEnable(); // same path as turning the switch on
                })
                .show();
    }

    // ---------- account name ----------

    private void renderAccount() { renderAccount(null); }

    /** Shows the signed-in account's name (or the name just saved), its first letter and email. */
    private void renderAccount(@Nullable String savedName) {
        View v = getView();
        if (!isAdded() || v == null) return;
        User me = null;
        try (DatabaseHelper db = new DatabaseHelper(requireContext())) {
            me = db.getUser(accountId);
        } catch (RuntimeException e) {
            android.util.Log.e("SettingsFragment", "Unable to load account", e);
        }
        TextView tvAccount = v.findViewById(R.id.tvAccount);
        TextView tvName = v.findViewById(R.id.tvAccountName);
        TextView tvAvatar = v.findViewById(R.id.tvAvatar);
        String cloudName = cloudDisplayName(); // cloud mode: Firebase is the source of truth
        String name = savedName != null ? savedName : cloudName != null ? cloudName
                : me != null && me.name != null ? me.name.trim() : "";
        if (me != null) tvAccount.setText(getString(R.string.logged_in_as, me.email));
        tvName.setText(name);
        tvName.setVisibility(name.isEmpty() ? View.GONE : View.VISIBLE);
        String initialFrom = !name.isEmpty() ? name : me != null && me.email != null ? me.email.trim() : "";
        tvAvatar.setText(initialFrom.isEmpty() ? "" : initialFrom.substring(0, initialFrom.offsetByCodePoints(0, 1))
                .toUpperCase(java.util.Locale.getDefault()));
        v.findViewById(R.id.btnEditName).setEnabled(me != null);
    }

    private String currentName() {
        String cloudName = cloudDisplayName();
        if (cloudName != null) return cloudName;
        try (DatabaseHelper db = new DatabaseHelper(requireContext())) {
            User me = db.getUser(accountId);
            return me != null && me.name != null ? me.name.trim() : "";
        } catch (RuntimeException e) {
            return "";
        }
    }

    /**
     * Cloud mode: Firebase Authentication is the source of the account name. Copies it into the
     * local account record when they differ (for example after a change on another device).
     * With fromServer, the profile is refreshed first; failures are ignored (the shown name stays).
     */
    private void syncCloudName(boolean fromServer) {
        if (!CloudAccounts.enabled() || savingName) return;
        com.google.firebase.auth.FirebaseUser user = CloudAccounts.currentUser();
        if (user == null) return;
        final String uid = user.getUid();
        final android.content.Context app = requireContext().getApplicationContext();
        if (!fromServer) {
            copyCloudName(app, uid);
            renderAccount();
            return;
        }
        if (CloudAccounts.isOffline(app)) return;
        try {
            user.reload().addOnCompleteListener(t -> {
                if (!t.isSuccessful() || savingName) return;
                int result = copyCloudName(app, uid);
                if (result != LOCAL_SKIPPED && isAdded() && isActiveAccount(app, uid)) renderAccount();
            });
        } catch (RuntimeException ignored) { } // the local name simply stays as it is
    }

    // Result of copying the Firebase name into the local account record
    private static final int LOCAL_UPDATED = 1;  // the local record was changed to the cloud name
    private static final int LOCAL_SAME = 2;     // the local record already had the cloud name
    private static final int LOCAL_FAILED = 3;   // the local record could not be read or written
    private static final int LOCAL_SKIPPED = 4;  // another account is active now, or no cloud name

    /** True while the given Firebase user is still this screen's signed-in account. */
    private boolean isActiveAccount(android.content.Context app, String uid) {
        com.google.firebase.auth.FirebaseUser user = CloudAccounts.currentUser();
        return user != null && uid.equals(user.getUid()) && accountId > 0 && Prefs.getUserId(app) == accountId;
    }

    /** Cloud mode: the Firebase display name of this screen's account, or null if not available. */
    @Nullable
    private String cloudDisplayName() {
        if (!CloudAccounts.enabled() || !isAdded()) return null;
        com.google.firebase.auth.FirebaseUser user = CloudAccounts.currentUser();
        if (user == null || !isActiveAccount(requireContext().getApplicationContext(), user.getUid())) return null;
        String name = user.getDisplayName() == null ? "" : user.getDisplayName().trim();
        return name.isEmpty() ? null : name;
    }

    /**
     * Writes the Firebase display name to the local record of the same, still signed-in account.
     * Only ever copies cloud to local, so an older local name never replaces the cloud name.
     */
    private int copyCloudName(android.content.Context app, String uid) {
        if (!isActiveAccount(app, uid)) return LOCAL_SKIPPED;
        com.google.firebase.auth.FirebaseUser user = CloudAccounts.currentUser();
        String cloudName = user == null || user.getDisplayName() == null ? "" : user.getDisplayName().trim();
        if (cloudName.isEmpty()) return LOCAL_SKIPPED;
        try (DatabaseHelper db = new DatabaseHelper(app)) {
            User me = db.getUser(accountId);
            if (me == null) return LOCAL_FAILED;
            if (cloudName.equals(me.name == null ? null : me.name.trim())) return LOCAL_SAME;
            return db.updateUserName(accountId, cloudName) ? LOCAL_UPDATED : LOCAL_FAILED;
        } catch (RuntimeException e) {
            android.util.Log.e("SettingsFragment", "Unable to update the local account name", e);
            return LOCAL_FAILED;
        }
    }

    /** "Edit name" dialog: only the display name can be changed here. */
    private void showEditNameDialog() {
        if (!isAdded() || (nameDialog != null && nameDialog.isShowing())) return;
        View content = getLayoutInflater().inflate(R.layout.dialog_edit_name, null);
        android.widget.EditText et = content.findViewById(R.id.etEditName);
        TextView err = content.findViewById(R.id.tvEditNameError);
        et.setText(currentName());
        et.setSelection(et.getText().length());
        nameDialog = new androidx.appcompat.app.AlertDialog.Builder(requireContext())
                .setTitle(R.string.edit_name)
                .setView(content)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.save, null) // set below so errors keep the dialog open
                .create();
        nameDialog.setOnShowListener(d -> nameDialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE)
                .setOnClickListener(x -> saveName(et, err)));
        et.setOnEditorActionListener((tv, action, event) -> {
            if (action == android.view.inputmethod.EditorInfo.IME_ACTION_DONE) {
                saveName(et, err);
                return true;
            }
            return false;
        });
        if (nameDialog.getWindow() != null) {
            nameDialog.getWindow().setSoftInputMode(
                    android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        }
        nameDialog.show();
        et.requestFocus();
    }

    private void saveName(android.widget.EditText et, TextView err) {
        if (savingName || !isAdded() || nameDialog == null) return;
        String name = et.getText().toString().trim(); // same rule as Sign up: trimmed, not empty
        if (name.isEmpty()) {
            showNameError(et, err, R.string.err_name_required);
            return;
        }
        err.setVisibility(View.GONE);
        et.setBackgroundResource(R.drawable.bg_field);
        if (name.equals(currentName())) { nameDialog.dismiss(); return; } // nothing changed

        if (!CloudAccounts.enabled()) {
            boolean ok;
            try (DatabaseHelper db = new DatabaseHelper(requireContext())) {
                ok = db.updateUserName(accountId, name);
            } catch (RuntimeException e) {
                android.util.Log.e("SettingsFragment", "Unable to update the account name", e);
                ok = false;
            }
            if (!ok) { showNameError(et, err, R.string.err_name_update_failed); return; }
            onNameSaved(name, R.string.msg_name_updated);
            return;
        }

        com.google.firebase.auth.FirebaseUser user = CloudAccounts.currentUser();
        final android.content.Context app = requireContext().getApplicationContext();
        if (user == null || Prefs.getUserId(app) != accountId) {
            showNameError(et, err, R.string.err_name_update_failed);
            return;
        }
        if (CloudAccounts.isOffline(app)) {
            showNameError(et, err, R.string.err_no_internet);
            return;
        }
        final String uid = user.getUid();
        boolean wasOnline = CloudAccounts.isOnline(app);
        setSavingName(true);
        com.google.firebase.auth.UserProfileChangeRequest change =
                new com.google.firebase.auth.UserProfileChangeRequest.Builder().setDisplayName(name).build();
        try {
            user.updateProfile(change).addOnCompleteListener(task -> {
                // Firebase now holds the new name: copy it locally even if this screen has closed.
                // Never rolled back; a failed local copy is repaired when Settings opens again.
                int local = task.isSuccessful() ? copyCloudName(app, uid) : LOCAL_SKIPPED;
                if (!isAdded() || nameDialog == null) { savingName = false; return; }
                setSavingName(false);
                if (!isActiveAccount(app, uid)) { // signed out or another account meanwhile
                    nameDialog.dismiss();
                    return;
                }
                if (task.isSuccessful()) {
                    String confirmed = cloudDisplayName();
                    onNameSaved(confirmed != null ? confirmed : name,
                            local == LOCAL_UPDATED || local == LOCAL_SAME
                                    ? R.string.msg_name_updated : R.string.msg_name_local_sync_pending);
                } else {
                    showNameError(et, err, CloudAccounts.authError(app, task.getException(),
                            R.string.err_name_update_failed, wasOnline));
                }
            });
        } catch (RuntimeException e) {
            setSavingName(false);
            showNameError(et, err, R.string.err_name_update_failed);
        }
    }

    private void onNameSaved(String name, int message) {
        if (nameDialog != null) nameDialog.dismiss();
        renderAccount(name);
        toast(getString(message));
    }

    /** While a cloud update runs: no second Save, no Cancel, and the dialog cannot be dismissed. */
    private void setSavingName(boolean saving) {
        savingName = saving;
        if (nameDialog == null) return;
        nameDialog.setCancelable(!saving);
        nameDialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setEnabled(!saving);
        nameDialog.getButton(android.content.DialogInterface.BUTTON_NEGATIVE).setEnabled(!saving);
        View field = nameDialog.findViewById(R.id.etEditName);
        if (field != null) field.setEnabled(!saving);
    }

    private void showNameError(android.widget.EditText et, TextView err, int message) {
        err.setText(message);
        err.setVisibility(View.VISIBLE);
        et.setBackgroundResource(R.drawable.bg_field_error);
    }

    private void toast(String s) {
        Toast.makeText(requireContext(), s, Toast.LENGTH_SHORT).show();
    }
}
