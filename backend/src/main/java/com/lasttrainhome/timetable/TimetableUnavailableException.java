package com.lasttrainhome.timetable;

/** No timetable could be imported yet. */
public final class TimetableUnavailableException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    TimetableUnavailableException() {
        super("The timetable is not available at the moment");
    }
}
