package com.expiryguard.app;

import android.Manifest;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

public class MainActivity extends AppCompatActivity
        implements FilterFragment.Listener, ProductAdapter.Listener {

    private DatabaseHelper db;
    private ProductAdapter adapter;
    private TextView tvEmpty;
    private android.widget.EditText etSearch;
    private TextView tvSyncState;
    private com.google.firebase.firestore.ListenerRegistration syncListener;
    // Cloud mode: the sync status shown on Home (one of the R.string.sync_* messages, or 0).
    private int syncState;
    private static final long SYNC_TIMEOUT_MS = 20_000; // still not synced while online: report a failure
    private final android.os.Handler syncHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable syncTimeout = () -> {
        if (syncState == R.string.sync_connecting && !CloudAccounts.isOffline(this)) setSyncState(R.string.sync_error);
    };
    private android.net.ConnectivityManager.NetworkCallback networkCallback;
    private boolean deleting;

    private final ActivityResultLauncher<String> permissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
                if (!granted) {
                    Toast.makeText(this, R.string.msg_notifications_blocked, Toast.LENGTH_LONG).show();
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!Prefs.isLoggedIn(this)) {
            startActivity(new Intent(this, LoginActivity.class));
            finish();
            return;
        }
        setContentView(R.layout.activity_main);
        db = new DatabaseHelper(this);

        RecyclerView rv = findViewById(R.id.rvProducts);
        rv.setLayoutManager(new LinearLayoutManager(this));
        adapter = new ProductAdapter(this);
        rv.setAdapter(adapter);
        tvEmpty = findViewById(R.id.tvEmpty);
        etSearch = findViewById(R.id.etSearch);
        etSearch.clearFocus();
        findViewById(R.id.rvProducts).setFocusableInTouchMode(true);
        findViewById(R.id.rvProducts).requestFocus();
        tvSyncState = findViewById(R.id.tvSyncState);
        // Display only: the tagline under "My products" is shown when the screen is tall enough.
        findViewById(R.id.tvHomeTagline).setVisibility(
                getResources().getBoolean(R.bool.show_home_tagline) ? View.VISIBLE : View.GONE);
        if (CloudAccounts.enabled()) tvSyncState.setVisibility(View.VISIBLE);
        View btnClearSearch = findViewById(R.id.btnClearSearch);
        btnClearSearch.setOnClickListener(v -> etSearch.setText("")); // list refreshes via the watcher
        etSearch.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                btnClearSearch.setVisibility(s.length() > 0 ? View.VISIBLE : View.GONE);
                refresh();
            }
            public void afterTextChanged(android.text.Editable s) { }
        });

        findViewById(R.id.fabAdd).setOnClickListener(v ->
                startActivity(new Intent(this, AddEditProductActivity.class)));
        findViewById(R.id.btnSettings).setOnClickListener(v ->
                startActivity(new Intent(this, SettingsActivity.class)));

        NotificationHelper.ensureChannel(this);
        NotificationHelper.scheduleDaily(this);
        // Ask automatically only once; after that the user turns notifications on in Settings.
        if (savedInstanceState == null && Build.VERSION.SDK_INT >= 33 && !Prefs.wasPermissionPrompted(this)
                && Prefs.isEnabled(this) && !NotificationHelper.hasPermission(this)) {
            Prefs.setPermissionPrompted(this);
            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS);
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (db == null || !CloudAccounts.enabled() || !Prefs.isLoggedIn(this)) return;
        startSync();
        registerNetworkCallback();
    }

    @Override
    protected void onStop() {
        unregisterNetworkCallback();
        stopSync();
        super.onStop();
    }

    // ---- cloud sync status (cloud mode only) ----

    private void startSync() {
        stopSync();
        setSyncState(CloudAccounts.isOffline(this) ? R.string.sync_offline : R.string.sync_connecting);
        try {
            syncListener = CloudProducts.listen(this, db, (message, refreshed) -> {
                if (isFinishing() || isDestroyed()) return;
                setSyncState(message);
                if (refreshed) refresh();
            });
        } catch (RuntimeException e) {
            setSyncState(CloudAccounts.isOffline(this) ? R.string.sync_offline : R.string.sync_error);
        }
    }

    private void stopSync() {
        syncHandler.removeCallbacks(syncTimeout);
        if (syncListener != null) { syncListener.remove(); syncListener = null; }
    }

    /** Shows a sync message with its icon and color; "Syncing" gets a timeout. */
    private void setSyncState(int message) {
        boolean changed = message != syncState;
        syncState = message;
        syncHandler.removeCallbacks(syncTimeout);
        if (message == R.string.sync_connecting) syncHandler.postDelayed(syncTimeout, SYNC_TIMEOUT_MS);
        int icon, color;
        if (message == R.string.sync_ready) { icon = R.drawable.ic_sync_done; color = R.color.sync_ok; }
        else if (message == R.string.sync_offline) { icon = R.drawable.ic_sync_offline; color = R.color.sync_offline; }
        else if (message == R.string.sync_error) { icon = R.drawable.ic_sync_error; color = R.color.sync_failed; }
        else { icon = R.drawable.ic_sync_progress; color = R.color.sync_neutral; }
        int c = androidx.core.content.ContextCompat.getColor(this, color);
        tvSyncState.setText(message);
        tvSyncState.setTextColor(c);
        tvSyncState.setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0);
        tvSyncState.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(c));
        // After a failure, tapping the status starts the sync again.
        boolean retry = message == R.string.sync_error;
        tvSyncState.setOnClickListener(retry ? v -> startSync() : null);
        tvSyncState.setClickable(retry);
        tvSyncState.setContentDescription(retry
                ? getString(message) + " " + getString(R.string.sync_retry_hint) : null);
        if (changed) refresh(); // the empty-list message depends on the sync state
    }

    /** Updates the status when the connection is lost or comes back. */
    private void registerNetworkCallback() {
        if (networkCallback != null) return;
        android.net.ConnectivityManager cm = getSystemService(android.net.ConnectivityManager.class);
        if (cm == null) return;
        networkCallback = new android.net.ConnectivityManager.NetworkCallback() {
            @Override public void onAvailable(android.net.Network network) { runOnUiThread(() -> onNetworkChanged()); }
            @Override public void onLost(android.net.Network network) { runOnUiThread(() -> onNetworkChanged()); }
        };
        try {
            cm.registerDefaultNetworkCallback(networkCallback);
        } catch (RuntimeException e) {
            networkCallback = null; // status still follows the Firestore listener
        }
    }

    private void unregisterNetworkCallback() {
        if (networkCallback == null) return;
        try {
            android.net.ConnectivityManager cm = getSystemService(android.net.ConnectivityManager.class);
            if (cm != null) cm.unregisterNetworkCallback(networkCallback);
        } catch (RuntimeException ignored) { }
        networkCallback = null;
    }

    private void onNetworkChanged() {
        if (isFinishing() || isDestroyed() || syncState == 0) return;
        if (CloudAccounts.isOffline(this)) {
            setSyncState(R.string.sync_offline);
        } else if (syncState == R.string.sync_offline || syncState == R.string.sync_error) {
            // Back online: start the listener again (a listener that reported an error has stopped).
            startSync();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (db == null) return; // not logged in, activity is closing
        if (!Prefs.isLoggedIn(this)) {
            startActivity(new Intent(this, LoginActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
            finish(); return;
        }
        refresh();
    }

    @Override
    public void onFilterChanged() { refresh(); }

    private FilterFragment filter() {
        return (FilterFragment) getSupportFragmentManager().findFragmentById(R.id.filterFragment);
    }

    private void refresh() {
        FilterFragment f = filter();
        if (f == null || adapter == null || etSearch == null || db == null) return;

        int warn = Prefs.getWarnDays(this);
        List<Product> all;
        try {
            all = db.getAllProducts();
        } catch (RuntimeException e) {
            android.util.Log.e("MainActivity", "Unable to load products", e);
            Toast.makeText(this, R.string.err_load_failed, Toast.LENGTH_SHORT).show();
            return;
        }

        int safe = 0, soon = 0, expired = 0;
        for (Product p : all) {
            int s = ExpiryUtils.status(ExpiryUtils.daysLeft(p), warn);
            if (s == ExpiryUtils.SAFE) safe++;
            else if (s == ExpiryUtils.SOON) soon++;
            else expired++;
        }
        f.setCounts(safe, soon, expired);

        String search = etSearch.getText().toString().trim().toLowerCase(java.util.Locale.ROOT);
        List<Product> shown = new ArrayList<>();
        for (Product p : all) {
            if (!p.name.toLowerCase(java.util.Locale.ROOT).contains(search)) continue;
            if (f.getStatusFilter() >= 0
                    && ExpiryUtils.status(ExpiryUtils.daysLeft(p), warn) != f.getStatusFilter()) continue;
            if (f.getCategory() != null && !f.getCategory().equals(p.category)) continue;
            shown.add(p);
        }

        Comparator<Product> byDate = (a, b) -> Integer.compare(ExpiryUtils.daysLeft(a), ExpiryUtils.daysLeft(b));
        Comparator<Product> byName = (a, b) -> a.name.compareToIgnoreCase(b.name);
        switch (f.getSort()) {
            case FilterFragment.SORT_LATEST: Collections.sort(shown, Collections.reverseOrder(byDate)); break;
            case FilterFragment.SORT_AZ: Collections.sort(shown, byName); break;
            case FilterFragment.SORT_ZA: Collections.sort(shown, Collections.reverseOrder(byName)); break;
            default: Collections.sort(shown, byDate);
        }

        adapter.submit(shown, warn);
        if (shown.isEmpty()) {
            // Cloud mode before a successful sync: an empty local cache does not mean the cloud is empty.
            boolean waitingForCloud = CloudAccounts.enabled() && syncState != 0 && syncState != R.string.sync_ready;
            int emptyText = !all.isEmpty() ? R.string.empty_no_match
                    : waitingForCloud ? R.string.empty_waiting_sync : R.string.empty_no_products;
            tvEmpty.setText(emptyText);
            // Display only: an icon above the message that matches the empty state.
            int emptyIcon = emptyText == R.string.empty_no_match ? R.drawable.ic_empty_search
                    : emptyText == R.string.empty_waiting_sync ? R.drawable.ic_empty_sync : R.drawable.ic_empty_inventory;
            tvEmpty.setCompoundDrawablesRelativeWithIntrinsicBounds(0, emptyIcon, 0, 0);
            tvEmpty.setVisibility(View.VISIBLE);
        } else {
            tvEmpty.setVisibility(View.GONE);
        }
    }

    @Override
    public void onEdit(Product p) {
        startActivity(new Intent(this, AddEditProductActivity.class)
                .putExtra(AddEditProductActivity.EXTRA_PRODUCT_ID, p.id));
    }

    @Override
    public void onDetails(Product p) {
        startActivity(new Intent(this, ProductDetailsActivity.class)
                .putExtra(ProductDetailsActivity.EXTRA_PRODUCT_ID, p.id));
    }

    @Override
    public void onDelete(Product p) {
        if (deleting) return;
        DialogUtils.showDelete(this, p, () -> {
            Product current = findProduct(p.id);
            if (current == null) { showUnavailable(); return; }
            if (CloudAccounts.enabled()) {
                if (CloudAccounts.isOffline(this)) {
                    Toast.makeText(this, R.string.err_no_internet, Toast.LENGTH_SHORT).show();
                    return;
                }
                deleting = true;
                Toast.makeText(this, R.string.sync_delete, Toast.LENGTH_SHORT).show();
                try {
                    CloudProducts.delete(this, db, current, (committed, cached, error) -> {
                        deleting = false;
                        if (isFinishing() || isDestroyed()) return;
                        int message = committed ? (cached ? R.string.msg_deleted : R.string.sync_cache_failed)
                                : (error != 0 ? error : R.string.err_delete_failed);
                        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
                        refresh();
                    });
                } catch (RuntimeException e) {
                    deleting = false;
                    Toast.makeText(this, R.string.err_delete_failed, Toast.LENGTH_SHORT).show();
                }
                return;
            }
            int rows;
            try {
                rows = db.deleteProduct(p.id);
            } catch (RuntimeException e) {
                android.util.Log.e("MainActivity", "Unable to delete product", e);
                rows = -1;
            }
            if (rows == 0) { showUnavailable(); return; }
            if (rows != 1) {
                Toast.makeText(this, R.string.err_delete_failed, Toast.LENGTH_SHORT).show();
                refresh();
                return;
            }
            PhotoUtils.delete(current.photoPath);
            Toast.makeText(this, R.string.msg_deleted, Toast.LENGTH_SHORT).show();
            refresh();
        });
    }

    @Override
    public void onPhoto(Product p) {
        Product current = findProduct(p.id);
        if (current != null) DialogUtils.showPhoto(this, current);
        else showUnavailable();
    }

    private boolean loadFailed; // last lookup failed because of a database error

    private Product findProduct(long id) {
        loadFailed = false;
        try {
            return db.getProduct(id);
        } catch (RuntimeException e) {
            android.util.Log.e("MainActivity", "Unable to load product", e);
            loadFailed = true;
            return null;
        }
    }

    /** The product was removed (for example on another device): say so and refresh the list. */
    private void showUnavailable() {
        Toast.makeText(this, loadFailed ? R.string.err_load_failed : R.string.msg_product_unavailable,
                Toast.LENGTH_SHORT).show();
        refresh();
    }
}
