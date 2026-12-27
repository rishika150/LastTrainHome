package com.lasttrainhome.groups;

import java.time.LocalDate;

/** What the host decides for everyone. */
public record GroupSettings(LocalDate travelDate, int minimumMinutes, int bufferMinutes) {

    public GroupSettings {
        if (minimumMinutes < 1 || minimumMinutes > 720) {
            throw GroupProblem.invalid("minimumMinutes", "must be between 1 and 720");
        }
        if (bufferMinutes < 0 || bufferMinutes > 10) {
            throw GroupProblem.invalid("bufferMinutes", "must be between 0 and 10");
        }
    }
}
