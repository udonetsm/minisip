package ru.minisip.app.settings;

import android.content.Context;
import android.view.View;

/**
 * Vertical scroll container which reveals a hidden control when the user keeps
 * pulling up at the bottom of the content for one second.
 */
public interface DeleteReveal {

    interface Events {
        /** Checked on every touch event and again before the control is revealed. */
        boolean isRevealAllowed();
    }

    /**
     * @param content scrollable content
     * @param hidden  control inside the content; it is revealed only while it is {@link View#GONE}
     */
    static DeleteReveal create(Context ctx, View content, View hidden, Events events) {
        return new DeleteRevealView(ctx, content, hidden, events);
    }

    View view();

    /** Cancels a pending reveal; call when the view is destroyed. */
    void release();
}
