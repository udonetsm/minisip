package ru.minisip.app.settings;

import android.content.Context;
import android.view.View;

import java.util.Set;

/**
 * Call history panel: a list of call sessions with scroll, save and clear controls.
 */
public interface CallHistory {

    interface Events {
        /** Current call log text, used for copying. */
        String logText();

        void onSaveToFile();

        void onClearRequested();

        void onNumberSelected(String number);
    }

    /**
     * @param expandedSessions keys of expanded sessions; owned by the caller so that the state
     *                         survives view re-creation
     */
    static CallHistory create(Context ctx, Set<String> expandedSessions, Events events) {
        return new CallHistoryView(ctx, expandedSessions, events);
    }

    View view();

    /** Rebuilds the list from the log text. */
    void show(String logText);
}
