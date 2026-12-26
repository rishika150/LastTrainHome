package com.lasttrainhome.transit;

import java.util.List;

/** One train run, with its stops in travel order. */
public record Trip(String id, List<StopTime> stopTimes) {

    public Trip {
        stopTimes = List.copyOf(stopTimes);
    }
}
