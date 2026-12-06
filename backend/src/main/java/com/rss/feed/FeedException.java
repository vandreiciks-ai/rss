package com.rss.feed;

/** A feed could not be fetched or parsed. The message is safe to show to API callers. */
public class FeedException extends RuntimeException {

    public FeedException(String message) {
        super(message);
    }

    public FeedException(String message, Throwable cause) {
        super(message, cause);
    }
}
