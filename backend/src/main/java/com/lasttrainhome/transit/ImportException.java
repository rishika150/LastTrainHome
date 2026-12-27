package com.lasttrainhome.transit;

/** Explains why a timetable could not be imported. The message says where the problem is. */
public final class ImportException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public enum Reason {
        /** The archive is missing, damaged or too large. */
        UNREADABLE,
        /** The data breaks the rules of GTFS. */
        INVALID_DATA,
        /** The data may be valid GTFS, but this application cannot represent it correctly. */
        UNSUPPORTED
    }

    private final Reason reason;

    ImportException(Reason reason, String message) {
        this(reason, message, null);
    }

    ImportException(Reason reason, String message, Throwable cause) {
        super(message, cause);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
