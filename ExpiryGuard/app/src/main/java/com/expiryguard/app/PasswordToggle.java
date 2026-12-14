package com.expiryguard.app;

import android.text.method.HideReturnsTransformationMethod;
import android.text.method.PasswordTransformationMethod;
import android.widget.EditText;
import android.widget.ImageButton;

/**
 * Show/hide control for a password field. Passwords start hidden; the field keeps its
 * textPassword input type (so autofill and validation are unchanged) and the cursor or
 * selection stays where it was when visibility is switched.
 */
final class PasswordToggle {
    private PasswordToggle() { }

    static void attach(EditText field, ImageButton toggle) {
        render(field, toggle);
        toggle.setOnClickListener(v -> {
            int start = field.getSelectionStart();
            int end = field.getSelectionEnd();
            field.setTransformationMethod(isHidden(field)
                    ? HideReturnsTransformationMethod.getInstance()
                    : PasswordTransformationMethod.getInstance());
            if (start >= 0 && end >= 0) field.setSelection(start, end);
            render(field, toggle);
        });
    }

    private static boolean isHidden(EditText field) {
        return field.getTransformationMethod() instanceof PasswordTransformationMethod;
    }

    private static void render(EditText field, ImageButton toggle) {
        boolean hidden = isHidden(field);
        toggle.setImageResource(hidden ? R.drawable.ic_visibility : R.drawable.ic_visibility_off);
        toggle.setContentDescription(field.getContext().getString(
                hidden ? R.string.show_password : R.string.hide_password));
    }
}
