package com.lasttrainhome.transit;

import java.util.List;

/** A scheduled train, which runs on every date of its service. Its stops are in travel order. */
public record Trip(String id, Route route, String serviceId, List<StopTime> stopTimes) {

    public Trip {
        stopTimes = List.copyOf(stopTimes);
    }
}
