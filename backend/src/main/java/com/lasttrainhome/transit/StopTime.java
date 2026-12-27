package com.lasttrainhome.transit;

/**
 * One stop made by a train. Times are seconds from midnight on the date used by its trip or run.
 * A station without separate platforms is its own platform.
 */
public record StopTime(String stationId, String platformId, int arrival, int departure,
        boolean canBoard, boolean canAlight) {

    StopTime shiftedBy(int seconds) {
        return new StopTime(stationId, platformId, arrival + seconds, departure + seconds, canBoard, canAlight);
    }
}
