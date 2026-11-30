package ru.minisip.app.settings;

import android.content.ClipData;
import android.view.DragEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;

/**
 * Cards in a vertical column which can be reordered by drag and drop.
 * A card is identified by its {@link Integer} view tag.
 */
public final class CardReorder {

    public interface Events {
        /** Receives comma separated card tags in their current order. */
        void onOrderChanged(String order);
    }

    private final LinearLayout column;
    private final Events events;
    private View draggedCard;

    private CardReorder(LinearLayout column, Events events) {
        this.column = column;
        this.events = events;
    }

    /**
     * Appends the cards to the column and enables their reordering.
     *
     * @param cards          tagged cards; those missing in the saved order are appended in array order
     * @param savedOrder     comma separated card tags
     * @param bottomMarginPx space below each card
     */
    public static void attach(LinearLayout column, View[] cards, String savedOrder,
                              int bottomMarginPx, Events events) {
        CardReorder reorder = new CardReorder(column, events);
        for (View card : cards) {
            reorder.enableDrag(card);
        }
        for (String idStr : savedOrder.split(",")) {
            try {
                int id = Integer.parseInt(idStr.trim());
                for (View card : cards) {
                    if (Integer.valueOf(id).equals(card.getTag())) {
                        reorder.append(card, bottomMarginPx);
                    }
                }
            } catch (NumberFormatException ignored) {
            }
        }
        for (View card : cards) {
            reorder.append(card, bottomMarginPx);
        }
    }

    private void append(View card, int bottomMarginPx) {
        if (card.getParent() != null) return;
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = bottomMarginPx;
        column.addView(card, lp);
    }

    private void enableDrag(View card) {
        card.setOnLongClickListener(v -> {
            draggedCard = card;
            ClipData data = ClipData.newPlainText("blockTag", String.valueOf(card.getTag()));
            View.DragShadowBuilder shadow = new View.DragShadowBuilder(v);
            v.startDragAndDrop(data, shadow, card, 0);
            return true;
        });

        card.setOnDragListener((v, event) -> {
            switch (event.getAction()) {
                case DragEvent.ACTION_DRAG_STARTED:
                    if (draggedCard == card) {
                        card.setAlpha(0.2f);
                    }
                    return true;

                case DragEvent.ACTION_DRAG_ENTERED:
                case DragEvent.ACTION_DRAG_LOCATION:
                    if (draggedCard != null && draggedCard != card) {
                        int indexA = column.indexOfChild(draggedCard);
                        int indexB = column.indexOfChild(card);
                        if (indexA >= 0 && indexB >= 0 && indexA != indexB) {
                            column.removeView(draggedCard);
                            column.addView(draggedCard, indexB);
                        }
                    }
                    return true;

                case DragEvent.ACTION_DROP:
                    if (draggedCard != null) {
                        draggedCard.setAlpha(1.0f);
                    }
                    reportOrder();
                    return true;

                case DragEvent.ACTION_DRAG_ENDED:
                    if (draggedCard != null) {
                        draggedCard.setAlpha(1.0f);
                        draggedCard = null;
                    }
                    reportOrder();
                    return true;
            }
            return true;
        });
    }

    private void reportOrder() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < column.getChildCount(); i++) {
            View child = column.getChildAt(i);
            if (child.getTag() instanceof Integer) {
                if (sb.length() > 0) sb.append(',');
                sb.append(child.getTag());
            }
        }
        events.onOrderChanged(sb.toString());
    }
}
