package com.mylivetv.app;

/** The guide shows three hours, starting at the last half hour. */
final class Timeline {
    static final long HALF_HOUR = 30 * 60_000L;
    static final long WINDOW = 6 * HALF_HOUR;

    private Timeline() {}

    static long start() {
        long now = System.currentTimeMillis();
        long offset = java.util.TimeZone.getDefault().getOffset(now);
        return ((now + offset) / HALF_HOUR) * HALF_HOUR - offset;
    }
}
