package ru.minisip.app.settings;

import android.content.Context;
import android.view.View;

/**
 * Footer with the app version, the update log toggle and its panel.
 * A long press on the version opens the update channel dialog.
 */
public interface UpdateFooter {

    interface Events {
        /** Read each time the channel dialog is opened. */
        boolean isPrerelease();

        void onChannelSelected(boolean prerelease);

        void onCheckRequested();
    }

    /**
     * @param logToggle control shown next to the version
     * @param logPanel  view shown below the version row
     */
    static UpdateFooter create(Context ctx, View logToggle, View logPanel, Events events) {
        return new UpdateFooterView(ctx, logToggle, logPanel, events);
    }

    View view();

    /** Cancels a pending long press; call when the view is destroyed. */
    void release();
}
