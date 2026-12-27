package com.lasttrainhome.transit;

import java.util.Map;
import java.util.OptionalInt;

/**
 * Walking times to use where a feed publishes none: first a reviewed time for the station, then an
 * assumed time. Only simulations may assume one. Otherwise a missing time is an error.
 */
public record WalkingDefaults(Map<String, Integer> reviewedSecondsByStation, OptionalInt assumedSeconds) {

    public static final int SIMULATION_SECONDS = 180;

    public WalkingDefaults {
        reviewedSecondsByStation = Map.copyOf(reviewedSecondsByStation);
        if (reviewedSecondsByStation.values().stream().anyMatch(seconds -> seconds < 0) || assumedSeconds.orElse(0) < 0) {
            throw new IllegalArgumentException("Walking times cannot be negative");
        }
    }

    public static WalkingDefaults none() {
        return new WalkingDefaults(Map.of(), OptionalInt.empty());
    }

    public static WalkingDefaults simulation() {
        return new WalkingDefaults(Map.of(), OptionalInt.of(SIMULATION_SECONDS));
    }
}
