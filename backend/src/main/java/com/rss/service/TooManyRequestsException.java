package com.rss.service;

/** Mapped to HTTP 429 by the API exception handler. */
public class TooManyRequestsException extends RuntimeException {

    public TooManyRequestsException(String message) {
        super(message);
    }
}
