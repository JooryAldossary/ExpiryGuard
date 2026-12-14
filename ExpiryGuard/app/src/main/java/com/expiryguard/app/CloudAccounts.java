package com.expiryguard.app;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import com.google.firebase.FirebaseNetworkException;
import com.google.firebase.FirebaseTooManyRequestsException;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException;
import com.google.firebase.auth.FirebaseAuthInvalidUserException;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.FirebaseFirestoreException;

/** Optional Firebase identity provider. A build without google-services.json remains local. */
public final class CloudAccounts {
    private CloudAccounts() { }
    public static boolean enabled() { return BuildConfig.CLOUD_ENABLED; }
    public static FirebaseAuth auth() { return FirebaseAuth.getInstance(); }
    public static FirebaseUser currentUser() { return enabled() ? auth().getCurrentUser() : null; }

    public static boolean bindVerifiedSession(Context context, FirebaseUser user) {
        if (user == null || !user.isEmailVerified() || user.getEmail() == null
                || currentUser() == null || !user.getUid().equals(currentUser().getUid())) return false;
        try (DatabaseHelper db = new DatabaseHelper(context)) {
            long id = db.bindCloudUser(user.getUid(), user.getDisplayName(), user.getEmail());
            if (id <= 0) return false;
            Prefs.setCloudSession(context, id, user.getUid());
            return true;
        } catch (RuntimeException e) {
            android.util.Log.e("CloudAccounts", "Unable to bind local cache account", e);
            return false;
        }
    }

    // ---------- user-facing error messages (never the raw exception text) ----------

    private static final int NET_UNKNOWN = 0, NET_NONE = 1, NET_INTERNET = 2, NET_VALIDATED = 3;

    /** What Android reports about the active network; NET_UNKNOWN if it cannot be read. */
    private static int networkState(Context context) {
        try {
            ConnectivityManager cm = context.getSystemService(ConnectivityManager.class);
            if (cm == null) return NET_UNKNOWN;
            Network network = cm.getActiveNetwork();
            NetworkCapabilities caps = network == null ? null : cm.getNetworkCapabilities(network);
            if (caps == null || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return NET_NONE;
            return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) ? NET_VALIDATED : NET_INTERNET;
        } catch (RuntimeException e) {
            return NET_UNKNOWN;
        }
    }

    /** True only when Android reports no usable internet connection (unknown counts as online). */
    public static boolean isOffline(Context context) { return networkState(context) == NET_NONE; }

    /** Snapshot taken before a cloud call, so a failure can tell "never online" from "connection lost". */
    public static boolean isOnline(Context context) { return !isOffline(context); }

    /**
     * Message for a connection-related failure, or 0 if the exception is not connection-related.
     * A connection message is used only when both the exception type and the device's
     * connectivity support it; a Firestore UNAVAILABLE error alone does not mean "offline".
     */
    public static int networkError(Context context, Exception e, boolean wasOnline) {
        boolean networkException = e instanceof FirebaseNetworkException;
        FirebaseFirestoreException.Code code = e instanceof FirebaseFirestoreException
                ? ((FirebaseFirestoreException) e).getCode() : null;
        boolean unavailable = code == FirebaseFirestoreException.Code.UNAVAILABLE;
        boolean timedOut = code == FirebaseFirestoreException.Code.DEADLINE_EXCEEDED;
        if (!networkException && !unavailable && !timedOut) return 0;

        if (isOffline(context)) {
            // Online when the operation started and offline now: the connection dropped mid-way.
            return wasOnline ? R.string.err_connection_lost : R.string.err_no_internet;
        }
        if (networkException || timedOut) return R.string.err_connection_lost;
        // UNAVAILABLE while Android reports a working internet connection: the service side failed.
        return networkState(context) == NET_VALIDATED ? R.string.err_service_unavailable : R.string.err_connection_lost;
    }

    /** Message for a failed Firebase Authentication call other than sign-in credentials. */
    public static int authError(Context context, Exception e, int fallback, boolean wasOnline) {
        if (e instanceof FirebaseTooManyRequestsException) return R.string.err_too_many_attempts;
        int network = networkError(context, e, wasOnline);
        return network != 0 ? network : fallback;
    }

    /** Message for a failed sign-in. Unknown accounts and wrong passwords get the same message. */
    public static int signInError(Context context, Exception e, boolean wasOnline) {
        if (e instanceof FirebaseAuthInvalidCredentialsException
                || e instanceof FirebaseAuthInvalidUserException) return R.string.err_login_failed;
        return authError(context, e, R.string.err_signin_failed, wasOnline);
    }

    /** Message for a failed Firestore product write; 0 means "use the operation's own message". */
    public static int productWriteError(Context context, Exception e, boolean wasOnline) {
        if (e instanceof FirebaseFirestoreException
                && ((FirebaseFirestoreException) e).getCode() == FirebaseFirestoreException.Code.NOT_FOUND) {
            return R.string.msg_product_unavailable;
        }
        return networkError(context, e, wasOnline);
    }
}
