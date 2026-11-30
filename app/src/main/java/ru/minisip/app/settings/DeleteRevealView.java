package ru.minisip.app.settings;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;

import androidx.core.widget.NestedScrollView;

final class DeleteRevealView extends NestedScrollView implements DeleteReveal {

    private final View content;
    private final View hidden;
    private final Events events;
    private final Handler holdHandler = new Handler(Looper.getMainLooper());
    private Runnable revealRunnable;
    private float touchDownY;

    DeleteRevealView(Context ctx, View content, View hidden, Events events) {
        super(ctx);
        this.content = content;
        this.hidden = hidden;
        this.events = events;
        setFillViewport(true);
        addView(content, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    @Override
    public View view() {
        return this;
    }

    @Override
    public void release() {
        cancelHoldTimer();
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        if (events.isRevealAllowed()) {
            switch (event.getAction()) {
                case MotionEvent.ACTION_DOWN:
                    touchDownY = event.getRawY();
                    cancelHoldTimer();
                    break;
                case MotionEvent.ACTION_MOVE:
                    boolean isAtBottom = !canScrollVertically(1);
                    float dy = touchDownY - event.getRawY();
                    if (isAtBottom && dy > UiKit.dp(getContext(), 10)) {
                        if (revealRunnable == null && hidden.getVisibility() == View.GONE) {
                            revealRunnable = this::reveal;
                            holdHandler.postDelayed(revealRunnable, 1000); // 1 second threshold
                        }
                    } else {
                        cancelHoldTimer();
                    }
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    cancelHoldTimer();
                    break;
            }
        }
        return super.dispatchTouchEvent(event);
    }

    private void reveal() {
        if (!events.isRevealAllowed()) return;
        hidden.setVisibility(View.VISIBLE);
        post(() -> {
            smoothScrollTo(0, content.getBottom());
            hidden.requestFocus();
        });
    }

    private void cancelHoldTimer() {
        if (revealRunnable != null) {
            holdHandler.removeCallbacks(revealRunnable);
            revealRunnable = null;
        }
    }
}
