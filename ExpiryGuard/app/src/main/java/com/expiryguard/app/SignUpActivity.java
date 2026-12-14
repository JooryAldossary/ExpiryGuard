package com.expiryguard.app;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

public class SignUpActivity extends AppCompatActivity {
    private static final int MIN_PASSWORD = 6;

    private EditText etName, etEmail, etPassword, etConfirm;
    private TextView tvNameError, tvEmailError, tvPasswordError, tvConfirmError;
    private boolean busy;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getOnBackPressedDispatcher().addCallback(this, new androidx.activity.OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() { if (!busy) finish(); }
        });
        setContentView(R.layout.activity_sign_up);

        if (CloudAccounts.enabled()) ((TextView) findViewById(R.id.tvSignupSubtitle))
                .setText(R.string.signup_cloud_subtitle);
        etName = findViewById(R.id.etName);
        etEmail = findViewById(R.id.etEmail);
        etPassword = findViewById(R.id.etPassword);
        etConfirm = findViewById(R.id.etConfirm);
        tvNameError = findViewById(R.id.etNameError);
        tvEmailError = findViewById(R.id.etEmailError);
        tvPasswordError = findViewById(R.id.etPasswordError);
        tvConfirmError = findViewById(R.id.etConfirmError);
        PasswordToggle.attach(etPassword, findViewById(R.id.btnTogglePassword));
        PasswordToggle.attach(etConfirm, findViewById(R.id.btnToggleConfirm));

        findViewById(R.id.btnSignUp).setOnClickListener(v -> attemptSignUp());
        findViewById(R.id.btnGoLogin).setOnClickListener(v -> finish()); // back to Login
        etConfirm.setOnEditorActionListener((tv, action, event) -> {
            if (action == EditorInfo.IME_ACTION_DONE) {
                attemptSignUp();
                return true;
            }
            return false;
        });
    }

    private void attemptSignUp() {
        if (busy) return;
        clearErrors();
        String name = etName.getText().toString().trim();
        String email = etEmail.getText().toString().trim();
        String password = etPassword.getText().toString();
        String confirm = etConfirm.getText().toString();

        boolean ok = true;
        if (name.isEmpty()) {
            showError(etName, tvNameError, R.string.err_name_required);
            ok = false;
        }
        if (!android.util.Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            showError(etEmail, tvEmailError, R.string.err_email_invalid);
            ok = false;
        }
        if (password.length() < MIN_PASSWORD) {
            showError(etPassword, tvPasswordError, R.string.err_password_short);
            ok = false;
        }
        if (!password.equals(confirm)) {
            showError(etConfirm, tvConfirmError, R.string.err_password_mismatch);
            ok = false;
        }
        if (!ok) return;

        if (CloudAccounts.enabled()) {
            cloudSignUp(name, email, password);
            return;
        }
        long id;
        try (DatabaseHelper db = new DatabaseHelper(this)) {
            id = db.addUser(name, email, password);
        } catch (RuntimeException e) {
            android.util.Log.e("SignUpActivity", "Local account creation failed", e);
            Toast.makeText(this, R.string.err_signup_failed, Toast.LENGTH_SHORT).show();
            return;
        }
        if (id < 0) {
            showError(etEmail, tvEmailError, R.string.err_email_taken);
            return;
        }
        Prefs.setUserId(this, id);
        Toast.makeText(this, R.string.msg_account_created, Toast.LENGTH_SHORT).show();
        Intent i = new Intent(this, MainActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(i);
    }

    private void setBusy(boolean value) {
        busy = value;
        findViewById(R.id.btnSignUp).setEnabled(!value);
        findViewById(R.id.btnGoLogin).setEnabled(!value);
    }

    private void cloudSignUp(String name, String email, String password) {
        if (CloudAccounts.isOffline(this)) {
            Toast.makeText(this, R.string.err_no_internet, Toast.LENGTH_LONG).show();
            return;
        }
        setBusy(true);
        boolean wasOnline = CloudAccounts.isOnline(this);
        CloudAccounts.auth().createUserWithEmailAndPassword(email, password).addOnCompleteListener(task -> {
            if (!task.isSuccessful()) {
                if (isFinishing() || isDestroyed()) return;
                setBusy(false);
                showCloudSignUpError(task.getException(), wasOnline);
                return;
            }
            com.google.firebase.auth.FirebaseUser user = task.getResult().getUser();
            if (user == null) {
                if (!isFinishing() && !isDestroyed()) {
                    setBusy(false);
                    Toast.makeText(this, R.string.err_signup_failed, Toast.LENGTH_SHORT).show();
                }
                return;
            }
            com.google.firebase.auth.UserProfileChangeRequest profile =
                    new com.google.firebase.auth.UserProfileChangeRequest.Builder().setDisplayName(name).build();
            user.updateProfile(profile).addOnCompleteListener(updated ->
                    user.sendEmailVerification().addOnCompleteListener(sent -> {
                        // The account exists even if sending the message failed. Login can resend it.
                        if (isFinishing() || isDestroyed()) return;
                        if (CloudAccounts.currentUser() != null
                                && user.getUid().equals(CloudAccounts.currentUser().getUid())) Prefs.logout(this);
                        Toast.makeText(this, sent.isSuccessful() ? R.string.verification_sent
                                : R.string.verification_send_failed, Toast.LENGTH_LONG).show();
                        finish();
                    }));
        });
    }

    /** Field-specific problems are shown on the field. An email that is already registered
     * gets the generic message so the form does not reveal which addresses have accounts. */
    private void showCloudSignUpError(Exception e, boolean wasOnline) {
        if (e instanceof com.google.firebase.auth.FirebaseAuthWeakPasswordException) {
            showError(etPassword, tvPasswordError, R.string.err_password_short);
        } else if (e instanceof com.google.firebase.auth.FirebaseAuthInvalidCredentialsException) {
            showError(etEmail, tvEmailError, R.string.err_email_invalid);
        } else {
            int message = CloudAccounts.authError(this, e, R.string.err_signup_failed, wasOnline);
            Toast.makeText(this, message, Toast.LENGTH_LONG).show();
        }
    }

    private void showError(EditText field, TextView error, int message) {
        error.setText(message);
        error.setVisibility(View.VISIBLE);
        field.setBackgroundResource(R.drawable.bg_field_error);
    }

    private void clearErrors() {
        TextView[] errors = {tvNameError, tvEmailError, tvPasswordError, tvConfirmError};
        EditText[] fields = {etName, etEmail, etPassword, etConfirm};
        for (TextView t : errors) t.setVisibility(View.GONE);
        for (EditText e : fields) e.setBackgroundResource(R.drawable.bg_field);
    }
}
