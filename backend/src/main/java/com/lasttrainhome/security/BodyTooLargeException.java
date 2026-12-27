package com.lasttrainhome.security;

import java.io.IOException;

public final class BodyTooLargeException extends IOException {

    private static final long serialVersionUID = 1L;

    BodyTooLargeException() {
        super("The request body is too large");
    }
}
