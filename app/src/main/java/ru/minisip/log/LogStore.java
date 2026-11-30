package ru.minisip.log;

import android.content.Context;

/** Persistent storage for log buffers. */
public interface LogStore {

    static LogStore create(Context ctx) {
        return new LogStoreImpl(ctx);
    }

    void attach(LogBuffer log, String key);
}
