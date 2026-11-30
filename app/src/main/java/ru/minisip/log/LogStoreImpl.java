package ru.minisip.log;

import android.content.Context;
import android.content.SharedPreferences;

final class LogStoreImpl implements LogStore {

    private static final String FILE = "minisip";
    private final SharedPreferences prefs;

    LogStoreImpl(Context ctx) {
        prefs = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    @Override
    public void attach(LogBuffer log, String key) {
        log.load(prefs.getString(key, ""));
        log.setPersist(() -> prefs.edit().putString(key, log.text()).apply());
    }
}
