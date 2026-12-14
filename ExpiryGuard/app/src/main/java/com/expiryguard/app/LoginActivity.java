package com.expiryguard.app;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

public class LoginActivity extends AppCompatActivity {
    private EditText etEmail, etPassword;
    private TextView tvEmailError, tvPasswordError;
    private boolean busy;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getOnBackPressedDispatcher().addCallback(this, new androidx.activity.OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() { if (!busy) finish(); }
        });
        setContentView(R.layout.activity_login);

        etEmail = findViewById(R.id.etEmail);
        etPassword = findViewById(R.id.etPassword);
        tvEmailError = findViewById(R.id.etEmailError);
        tvPasswordError = findViewById(R.id.etPasswordError);
        PasswordToggle.attach(etPassword, findViewById(R.id.btnTogglePassword));
        ((TextView) findViewById(R.id.tvAccountMode)).setText(CloudAccounts.enabled()
                ? R.string.mode_cloud : R.string.mode_local);
        if (CloudAccounts.enabled()) {
            NotificationHelper.cancelDaily(this);
            NotificationHelper.clearPosted(this);
            Prefs.logout(this);
            findViewById(R.id.btnForgotPassword).setVisibility(View.VISIBLE);
            findViewById(R.id.btnForgotPassword).setOnClickListener(v -> resetPassword());
        }

        findViewById(R.id.btnLogin).setOnClickListener(v -> attemptLogin());
        findViewById(R.id.btnGoSignUp).setOnClickListener(v ->
                startActivity(new Intent(this, SignUpActivity.class)));
        etPassword.setOnEditorActionListener((tv, action, event) -> {
            if (action == EditorInfo.IME_ACTION_DONE) {
                attemptLogin();
                return true;
            }
            return false;
        });
    }

    private void attemptLogin() {
        if (busy) return;
        clearErrors();
        String email = etEmail.getText().toString().trim();
        String password = etPassword.getText().toString();

        boolean ok = true;
        if (email.isEmpty() || !android.util.Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            showError(etEmail, tvEmailError, R.string.err_email_invalid);
            ok = false;
        }
        if (password.isEmpty()) {
            showError(etPassword, tvPasswordError, R.string.err_password_required);
            ok = false;
        }
        if (!ok) return;

        if (CloudAccounts.enabled()) {
            cloudLogin(email, password);
            return;
        }
        User user;
        try (DatabaseHelper db = new DatabaseHelper(this)) {
            user = db.login(email, password);
        } catch (RuntimeException e) {
            android.util.Log.e("LoginActivity", "Local sign-in failed", e);
            showError(etPassword, tvPasswordError, R.string.err_signin_failed);
            return;
        }
        if (user == null) {
            showError(etPassword, tvPasswordError, R.string.err_login_failed);
            return;
        }
        Prefs.setUserId(this, user.id);
        enterHome();
    }

    private void enterHome() {
        Intent i = new Intent(this, MainActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(i);
    }

    private void setBusy(boolean value) {
        busy = value;
        findViewById(R.id.btnLogin).setEnabled(!value);
        findViewById(R.id.btnGoSignUp).setEnabled(!value);
        findViewById(R.id.btnForgotPassword).setEnabled(!value);
    }

    private void cloudLogin(String email, String password) {
        if (CloudAccounts.isOffline(this)) {
            showError(etPassword, tvPasswordError, R.string.err_no_internet);
            return;
        }
        setBusy(true);
        boolean wasOnline = CloudAccounts.isOnline(this);
        CloudAccounts.auth().signInWithEmailAndPassword(email, password).addOnCompleteListener(task -> {
            if (isFinishing() || isDestroyed()) return;
            if (!task.isSuccessful()) {
                setBusy(false);
                showError(etPassword, tvPasswordError, CloudAccounts.signInError(this, task.getException(), wasOnline));
                return;
            }
            com.google.firebase.auth.FirebaseUser user = CloudAccounts.currentUser();
            if (user == null) {
                setBusy(false);
                showError(etPassword, tvPasswordError, R.string.err_signin_failed);
                return;
            }
            if (!user.isEmailVerified()) {
                // Only an authenticated account can request a verification email.
                new androidx.appcompat.app.AlertDialog.Builder(this)
                        .setTitle(R.string.verify_email_title)
                        .setMessage(R.string.verify_email_message)
                        .setCancelable(false)
                        .setNegativeButton(R.string.close, (dialog, which) -> {
                            Prefs.logout(this); setBusy(false);
                        })
                        .setPositiveButton(R.string.resend_verification, (dialog, which) -> {
                            if (CloudAccounts.isOffline(this)) {
                                Prefs.logout(this);
                                setBusy(false);
                                android.widget.Toast.makeText(this, R.string.err_no_internet,
                                        android.widget.Toast.LENGTH_LONG).show();
                                return;
                            }
                            boolean sendOnline = CloudAccounts.isOnline(this);
                            user.sendEmailVerification().addOnCompleteListener(sent -> {
                                if (isFinishing() || isDestroyed()) return;
                                if (CloudAccounts.currentUser() != null
                                        && user.getUid().equals(CloudAccounts.currentUser().getUid())) Prefs.logout(this);
                                setBusy(false);
                                android.widget.Toast.makeText(this, sent.isSuccessful()
                                        ? R.string.verification_sent
                                        : CloudAccounts.authError(this, sent.getException(), R.string.err_verification_failed, sendOnline),
                                        android.widget.Toast.LENGTH_LONG).show();
                            });
                        }).show();
                return;
            }
            // Force a fresh token so Firestore rules see the verified email claim.
            boolean tokenOnline = CloudAccounts.isOnline(this);
            user.getIdToken(true).addOnCompleteListener(token -> {
                if (isFinishing() || isDestroyed()) return;
                setBusy(false);
                if (token.isSuccessful() && CloudAccounts.bindVerifiedSession(this, user)) enterHome();
                else {
                    Prefs.logout(this);
                    showError(etPassword, tvPasswordError, token.isSuccessful() ? R.string.err_signin_failed
                            : CloudAccounts.authError(this, token.getException(), R.string.err_signin_failed, tokenOnline));
                }
            });
        });
    }

    private void resetPassword() {
        if (busy || !CloudAccounts.enabled()) return;
        clearErrors();
        String email = etEmail.getText().toString().trim();
        if (!android.util.Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            showError(etEmail, tvEmailError, R.string.err_email_invalid);
            return;
        }
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle(R.string.forgot_password)
                .setMessage(getString(R.string.reset_confirm, email))
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.send_reset, (dialog, which) -> {
                    if (CloudAccounts.isOffline(this)) { // says nothing about whether the account exists
                        android.widget.Toast.makeText(this, R.string.err_no_internet,
                                android.widget.Toast.LENGTH_LONG).show();
                        return;
                    }
                    setBusy(true);
                    boolean wasOnline = CloudAccounts.isOnline(this);
                    CloudAccounts.auth().sendPasswordResetEmail(email).addOnCompleteListener(task -> {
                        if (isFinishing() || isDestroyed()) return;
                        setBusy(false);
                        // Avoid exposing whether an account exists: only connection and rate-limit
                        // problems get their own message; every other outcome gets the generic reply.
                        Exception error = task.getException();
                        int message = R.string.reset_generic;
                        if (error instanceof com.google.firebase.FirebaseTooManyRequestsException) {
                            message = R.string.err_too_many_attempts;
                        } else if (error != null) {
                            int network = CloudAccounts.networkError(this, error, wasOnline);
                            if (network != 0) message = network;
                        }
                        android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_LONG).show();
                    });
                }).show();
    }

    private void showError(EditText field, TextView error, int message) {
        error.setText(message);
        error.setVisibility(View.VISIBLE);
        field.setBackgroundResource(R.drawable.bg_field_error);
    }

    private void clearErrors() {
        tvEmailError.setVisibility(View.GONE);
        tvPasswordError.setVisibility(View.GONE);
        etEmail.setBackgroundResource(R.drawable.bg_field);
        etPassword.setBackgroundResource(R.drawable.bg_field);
    }
}
