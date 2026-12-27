package com.lasttrainhome.planning;

import com.lasttrainhome.transit.Station;

/**
 * One change to one person's window that makes a meeting possible. The whole plan was calculated
 * again with the change, and the station and times are the best result.
 */
public record Suggestion(String participant, Constraint constraint, int originalTime, int suggestedTime,
        Station station, int start, int end) {

    public enum Constraint {
        AVAILABLE_EARLIER,
        HOME_LATER
    }

    public int durationSeconds() {
        return end - start;
    }
}
