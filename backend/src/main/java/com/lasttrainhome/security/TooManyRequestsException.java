package com.lasttrainhome.security;

public final class TooManyRequestsException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final long secondsToWait;

    TooManyRequestsException(long secondsToWait) {
        super("Too many requests. Try again in " + secondsToWait + " seconds");
        this.secondsToWait = secondsToWait;
    }

    public long secondsToWait() {
        return secondsToWait;
    }
}
