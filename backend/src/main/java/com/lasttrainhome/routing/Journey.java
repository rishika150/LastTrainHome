package com.lasttrainhome.routing;

import java.util.List;

/**
 * Travel between two stations, with a change between each pair of rides. It has no rides when the
 * person is already where they need to be.
 */
public record Journey(String originId, String destinationId, int departure, int arrival,
        List<Ride> rides, List<Change> changes) {

    public Journey {
        rides = List.copyOf(rides);
        changes = List.copyOf(changes);
    }

    static Journey stayingPut(String stationId, int time) {
        return new Journey(stationId, stationId, time, time, List.of(), List.of());
    }

    public int durationSeconds() {
        return arrival - departure;
    }

    public int walkingSeconds() {
        return changes.stream().mapToInt(Change::walkingSeconds).sum();
    }

    public int waitingSeconds() {
        return changes.stream().mapToInt(Change::waitingSeconds).sum();
    }
}
