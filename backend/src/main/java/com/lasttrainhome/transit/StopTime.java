package com.lasttrainhome.transit;

/** One stop made by a trip. Times are seconds from the start of the service day. */
public record StopTime(String stationId, int arrival, int departure) {
}
