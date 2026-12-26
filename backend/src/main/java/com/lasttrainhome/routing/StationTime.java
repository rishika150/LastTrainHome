package com.lasttrainhome.routing;

import com.lasttrainhome.transit.TrainRun;
import java.util.Optional;

/**
 * The best time found for one station: the earliest arrival there, or the latest departure from it.
 * The train is the one arrived on or departed on, and is empty when no travel is needed.
 */
public record StationTime(int time, int boardings, Optional<TrainRun> train) {
}
