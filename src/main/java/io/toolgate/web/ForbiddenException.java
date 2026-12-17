package io.toolgate.web;

/** The caller's API key does not cover what it asked for. Answered with 403. */
public class ForbiddenException extends RuntimeException {
    public ForbiddenException(String message) {
        super(message);
    }
}
