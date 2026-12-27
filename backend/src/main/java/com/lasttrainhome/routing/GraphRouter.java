package com.lasttrainhome.routing;

import com.lasttrainhome.routing.Dijkstra.Query;
import com.lasttrainhome.transit.Station;
import com.lasttrainhome.transit.StopTime;
import com.lasttrainhome.transit.Timetable;
import java.time.LocalDate;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Finds the best journeys to and from every station, allowing a limited number of changes.
 *
 * <p>One router serves every participant on a travel date. Times count from midnight on that date.
 * Stations that cannot be reached within the time window are absent from the result.
 *
 * <p>A change needs the walking time between its platforms plus a buffer chosen by the group.
 * Neither applies to the first boarding or to staying on a train. Walks between a station's
 * entrance and its platforms are taken as zero, because no timing for them is available.
 */
public final class GraphRouter {

    public static final int MAX_CHANGES = 3;
    private static final int MAX_BUFFER_SECONDS = 10 * 60;

    private final Set<String> stationIds;
    private final EventGraph graph;

    public GraphRouter(Timetable timetable, LocalDate travelDate, int bufferSeconds) {
        requireValidBuffer(bufferSeconds);
        stationIds = timetable.stations().stream().map(Station::id).collect(Collectors.toUnmodifiableSet());
        graph = new EventGraph(timetable.runsFor(travelDate), timetable.transfers(), bufferSeconds);
    }

    private GraphRouter(Set<String> stationIds, EventGraph graph) {
        this.stationIds = stationIds;
        this.graph = graph;
    }

    /** A router for the same trains with another buffer, without sorting them again. */
    public GraphRouter withBuffer(int bufferSeconds) {
        requireValidBuffer(bufferSeconds);
        return new GraphRouter(stationIds, graph.withBuffer(bufferSeconds));
    }

    /** Finds the earliest arrival at each station, then the fewest changes. */
    public JourneySearch earliestArrivals(String originId, int from, int until, int maxChanges) {
        requireValid(originId, from, until, maxChanges);
        Dijkstra.Result result = Dijkstra.search(graph.outgoing(), graph.times(), new Query(
                graph.firstWaits(originId, from), from, until - from, maxChanges + 1, false, Dijkstra.NONE));
        return new JourneySearch(graph, true, originId, from, result);
    }

    /**
     * Finds the latest departure from each station that reaches home in time, then the fewest
     * changes, then the earliest arrival home.
     */
    public JourneySearch latestDepartures(String homeId, int from, int until, int maxChanges) {
        requireValid(homeId, from, until, maxChanges);
        Dijkstra.Result result = Dijkstra.search(graph.incoming(), graph.times(), new Query(
                graph.arrivals(homeId, from, until), until, until - from, maxChanges + 1, true, Dijkstra.NONE));
        return new JourneySearch(graph, false, homeId, until, result);
    }

    /**
     * Finds the earliest way to finish a journey after missing one of its connecting trains, or empty
     * when the deadline cannot be met.
     *
     * <p>The rides before the change went as planned, and count towards the limit on changes. Someone
     * who has missed a train is still there when it leaves, so nothing earlier can be caught either.
     *
     * @param change the position of the change where the next train is missed, from 0
     */
    public Optional<Journey> afterMissing(Journey journey, int change, int until, int maxChanges) {
        StopTime arrival = journey.rides().get(change).alighting();
        Ride missed = journey.rides().get(change + 1);
        int[] sources = graph.connections(arrival, missed.boarding().departure());
        int boardingsLeft = maxChanges - change;
        Dijkstra.Result result = Dijkstra.search(graph.outgoing(), graph.times(), new Query(sources,
                arrival.arrival(), until - arrival.arrival(), boardingsLeft, false, graph.departure(missed)));
        JourneySearch search = new JourneySearch(graph, true, arrival.stationId(), arrival.arrival(), result);
        return search.reaches(journey.destinationId())
                ? Optional.of(search.journey(journey.destinationId())) : Optional.empty();
    }

    private void requireValid(String stationId, int from, int until, int maxChanges) {
        if (!stationIds.contains(stationId)) {
            throw new IllegalArgumentException("Unknown station " + stationId);
        }
        if (until < from) {
            throw new IllegalArgumentException("The window must not end before it starts");
        }
        if (maxChanges < 0 || maxChanges > MAX_CHANGES) {
            throw new IllegalArgumentException("Changes must be between 0 and " + MAX_CHANGES);
        }
    }

    private static void requireValidBuffer(int bufferSeconds) {
        if (bufferSeconds < 0 || bufferSeconds > MAX_BUFFER_SECONDS) {
            throw new IllegalArgumentException("The buffer must be between 0 and 10 minutes");
        }
    }
}
