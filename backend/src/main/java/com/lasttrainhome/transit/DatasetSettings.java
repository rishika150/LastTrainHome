package com.lasttrainhome.transit;

import java.util.Map;
import java.util.OptionalInt;

/**
 * What an operator states about a dataset before importing it.
 *
 * <p>Walking times fill the gaps in the feed: first a reviewed time for the station, then an
 * assumed time. Only a simulation may assume one, even if its trains come from a real timetable.
 *
 * @param permission why the data may be used, which is required for scheduled data
 */
public record DatasetSettings(Mode mode, String label, String source, String permission,
        Map<String, Integer> reviewedWalkingSeconds, OptionalInt assumedWalkingSeconds) {

    public enum Mode {
        SIMULATION,
        /** A real timetable whose source, permission and walking times have been checked by a person. */
        SCHEDULED
    }

    private static final int LONGEST_WALK = 60 * 60;

    public DatasetSettings {
        reviewedWalkingSeconds = Map.copyOf(reviewedWalkingSeconds);
        if (label.isBlank() || source.isBlank()) {
            throw new IllegalArgumentException("A dataset needs a label and a source");
        }
        if (reviewedWalkingSeconds.values().stream().anyMatch(seconds -> seconds < 0 || seconds > LONGEST_WALK)
                || assumedWalkingSeconds.orElse(0) < 0 || assumedWalkingSeconds.orElse(0) > LONGEST_WALK) {
            throw new IllegalArgumentException("Walking times must be between 0 seconds and one hour");
        }
        if (mode == Mode.SCHEDULED && assumedWalkingSeconds.isPresent()) {
            throw new IllegalArgumentException("Scheduled data cannot use an assumed walking time");
        }
        if (mode == Mode.SCHEDULED && permission.isBlank()) {
            throw new IllegalArgumentException("Scheduled data needs a note of the permission to use it");
        }
    }

    public static DatasetSettings simulation(String label, String source, int assumedWalkingSeconds) {
        return new DatasetSettings(Mode.SIMULATION, label, source, "", Map.of(), OptionalInt.of(assumedWalkingSeconds));
    }

    public static DatasetSettings scheduled(
            String label, String source, String permission, Map<String, Integer> reviewedWalkingSeconds) {
        return new DatasetSettings(
                Mode.SCHEDULED, label, source, permission, reviewedWalkingSeconds, OptionalInt.empty());
    }
}
