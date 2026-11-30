package ru.minisip.app.settings;

import androidx.fragment.app.Fragment;

/**
 * Saves log text to a file, requesting the storage permission where Android requires it.
 */
public interface LogSaver {

    /**
     * Registers an activity result launcher, so it must be called while {@code host} is being
     * initialized, for example from a field initializer.
     */
    static LogSaver create(Fragment host) {
        return new LogSaverImpl(host);
    }

    /** Saves the text and reports the outcome with a toast; {@code host} must be attached. */
    void save(String prefix, String text);
}
