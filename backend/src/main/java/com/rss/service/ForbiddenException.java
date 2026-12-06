package com.rss.service;

/** Mapped to HTTP 403 by the API exception handler. */
public class ForbiddenException extends RuntimeException {

    public ForbiddenException(String message) {
        super(message);
    }
}
