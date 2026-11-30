package ru.minisip.session;

/** Tracks which page owns the shared connection. */
public interface PageOwner {

    static PageOwner create() {
        return new PageOwnerImpl();
    }

    /** Returns -1 while no page has owned the connection. */
    int page();

    void claim(int page);

    boolean allowed(int page, boolean busy);
}
