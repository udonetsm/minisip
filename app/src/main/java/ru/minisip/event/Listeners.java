package ru.minisip.event;

/** Registry of change callbacks. */
public interface Listeners {

    static Listeners create() {
        return new ListenersImpl();
    }

    void add(Runnable listener);

    void remove(Runnable listener);

    void fire();
}
