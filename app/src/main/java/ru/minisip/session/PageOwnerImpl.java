package ru.minisip.session;

final class PageOwnerImpl implements PageOwner {

    private int owner = -1;

    @Override
    public int page() {
        return owner;
    }

    @Override
    public void claim(int page) {
        owner = page;
    }

    @Override
    public boolean allowed(int page, boolean busy) {
        return !busy || owner == page;
    }
}
