package com.rss.service;

/** The visitor already follows as many feeds as the free plan allows. */
public class FeedLimitException extends RuntimeException {

    private final int limit;

    public FeedLimitException(int limit) {
        super("The free plan includes up to " + limit + " feeds. Remove a feed to add another one. "
                + "More feeds will be available with a paid plan.");
        this.limit = limit;
    }

    public int getLimit() {
        return limit;
    }
}
