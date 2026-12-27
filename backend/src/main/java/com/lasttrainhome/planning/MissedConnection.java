package com.lasttrainhome.planning;

import com.lasttrainhome.routing.Journey;
import com.lasttrainhome.routing.Ride;
import java.util.Optional;

/**
 * What the timetable offers when one connecting train home is missed and everything before it went
 * as planned.
 *
 * @param stationId where the train is missed
 * @param fallback the earliest way home from there, or empty when the deadline would be missed
 */
public record MissedConnection(String stationId, Ride missed, Optional<Journey> fallback) {
}
