package com.lasttrainhome.transit;

/** One stop made by a train. Times are seconds from midnight on the date used by its trip or run. */
public record StopTime(String stationId, int arrival, int departure) {
}
