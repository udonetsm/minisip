package ru.minisip.event;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

final class ListenersImpl implements Listeners {

    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();

    @Override
    public void add(Runnable listener) {
        listeners.add(listener);
    }

    @Override
    public void remove(Runnable listener) {
        listeners.remove(listener);
    }

    @Override
    public void fire() {
        for (Runnable listener : listeners) {
            listener.run();
        }
    }
}
