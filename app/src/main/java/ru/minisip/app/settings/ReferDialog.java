package ru.minisip.app.settings;

import android.content.Context;

/**
 * Editable list of blind transfer contacts. Each contact is a {@code {login, name}} pair.
 */
public interface ReferDialog {

    interface Events {
        /** Saved contacts, read once when the dialog is shown. */
        String[][] load();

        /** Called with the whole list after every change. */
        void save(String[][] refers);

        /**
         * @param closeDialog closes this dialog; run it once the transfer has been started
         */
        void onTransferRequested(String login, Runnable closeDialog);
    }

    static ReferDialog create(Context ctx, Events events) {
        return new ReferDialogImpl(ctx, events);
    }

    void show();
}
