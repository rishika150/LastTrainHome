package com.lasttrainhome.routing;

import java.util.Optional;

/** Finds one person's best journeys on a travel date. Times count from midnight on that date. */
public interface Router {

    /** Finds the earliest arrival at each station, then the fewest changes. */
    JourneySearch earliestArrivals(String originId, int from, int until, int maxChanges);

    /**
     * Finds the latest departure from each station that reaches home in time, then the fewest
     * changes, then the earliest arrival home.
     */
    JourneySearch latestDepartures(String homeId, int from, int until, int maxChanges);

    /**
     * Finds the earliest way to finish a journey after missing one of its connecting trains, or empty
     * when the deadline cannot be met.
     *
     * <p>The rides before the change went as planned, and count towards the limit on changes. Someone
     * who has missed a train is still there when it leaves, so nothing earlier can be caught either.
     *
     * @param change the position of the change where the next train is missed, from 0
     */
    Optional<Journey> afterMissing(Journey journey, int change, int until, int maxChanges);
}
