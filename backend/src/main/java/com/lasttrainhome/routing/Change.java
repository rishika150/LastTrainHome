package com.lasttrainhome.routing;

/**
 * The time between two rides. Walking is the minimum time between the platforms, and is assumed
 * when no better value is known. Waiting is everything else, including the group's buffer.
 */
public record Change(String stationId, int walkingSeconds, int waitingSeconds, boolean walkAssumed) {
}
