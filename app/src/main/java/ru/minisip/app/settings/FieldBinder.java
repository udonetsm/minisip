package ru.minisip.app.settings;

import android.content.SharedPreferences;

import com.google.android.material.textfield.TextInputEditText;

/**
 * Keeps input fields and string preferences in sync.
 */
public interface FieldBinder {

    interface Listener {
        /** Called after an edit has been written to preferences. */
        void onSaved(String key);
    }

    static FieldBinder create(SharedPreferences prefs, Listener listener) {
        return new FieldBinderImpl(prefs, listener);
    }

    /** Auto-saves the field to {@code key} as text changes. Call once per field. */
    void autoSave(TextInputEditText field, String key);

    /**
     * Подтягивает поле из настроек (их мог поменять другой экземпляр этой же страницы).
     * Does not trigger auto-save.
     */
    void load(TextInputEditText field, String key);
}
