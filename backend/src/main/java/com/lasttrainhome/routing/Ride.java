package com.lasttrainhome.routing;

/** Time spent on one train, from boarding to getting off. */
public record Ride(String tripId, String fromStationId, int departure, String toStationId, int arrival) {
}
