package ru.minisip.app.settings;

import android.content.SharedPreferences;
import android.text.Editable;
import android.text.TextWatcher;

import com.google.android.material.textfield.TextInputEditText;

final class FieldBinderImpl implements FieldBinder {

    private final SharedPreferences prefs;
    private final Listener listener;
    /** Fields are being populated from preferences: suppress auto-save. */
    private boolean loading;

    FieldBinderImpl(SharedPreferences prefs, Listener listener) {
        this.prefs = prefs;
        this.listener = listener;
    }

    @Override
    public void autoSave(TextInputEditText field, String key) {
        field.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (loading) return;
                prefs.edit().putString(key, s.toString()).apply();
                listener.onSaved(key);
            }
        });
    }

    @Override
    public void load(TextInputEditText field, String key) {
        String v = prefs.getString(key, "");
        String current = field.getText() == null ? "" : field.getText().toString();
        if (current.equals(v)) return;
        loading = true;
        field.setText(v);
        loading = false;
    }
}
