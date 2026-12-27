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
public final class GraphRouter implements Router {

    public static final int MAX_CHANGES = 3;
    private static final int MAX_BUFFER_SECONDS = 10 * 60;

    private final Set<String> stationIds;
    private final EventGraph graph;
    private final int latest;

    public GraphRouter(Timetable timetable, LocalDate travelDate, int bufferSeconds) {
        this(timetable, travelDate, bufferSeconds, 2 * Timetable.SECONDS_PER_DAY);
    }

    /**
     * Leaves out trains that start too late to be used, which for an evening is much of the next day's
     * timetable. Time windows must then end by the latest time given.
     */
    public GraphRouter(Timetable timetable, LocalDate travelDate, int bufferSeconds, int latest) {
        requireValidBuffer(bufferSeconds);
        this.latest = latest;
        stationIds = timetable.stations().stream().map(Station::id).collect(Collectors.toUnmodifiableSet());
        graph = new EventGraph(timetable.runsFor(travelDate, latest), timetable.transfers(), bufferSeconds);
    }

    private GraphRouter(Set<String> stationIds, EventGraph graph, int latest) {
        this.stationIds = stationIds;
        this.graph = graph;
        this.latest = latest;
    }

    /** A router for the same trains with another buffer, without sorting them again. */
    public GraphRouter withBuffer(int bufferSeconds) {
        requireValidBuffer(bufferSeconds);
        return new GraphRouter(stationIds, graph.withBuffer(bufferSeconds), latest);
    }

    @Override
    public JourneySearch earliestArrivals(String originId, int from, int until, int maxChanges) {
        requireValid(originId, from, until, maxChanges);
        Dijkstra.Result result = Dijkstra.search(graph, new Query(
                graph.firstWaits(originId, from), graph.station(originId), from, until - from, maxChanges + 1, true,
                Dijkstra.NONE, Dijkstra.NONE));
        return new JourneySearch(graph, true, originId, from, result);
    }

    @Override
    public JourneySearch latestDepartures(String homeId, int from, int until, int maxChanges) {
        requireValid(homeId, from, until, maxChanges);
        Dijkstra.Result result = Dijkstra.search(graph, new Query(
                graph.arrivals(homeId, from, until), graph.station(homeId), until, until - from, maxChanges + 1, false,
                Dijkstra.NONE, Dijkstra.NONE));
        return new JourneySearch(graph, false, homeId, until, result);
    }

    @Override
    public Optional<Journey> afterMissing(Journey journey, int change, int until, int maxChanges) {
        StopTime arrival = journey.rides().get(change).alighting();
        Ride missed = journey.rides().get(change + 1);
        int[] sources = graph.connections(arrival, missed.boarding().departure());
        int boardingsLeft = maxChanges - change;
        Dijkstra.Result result = Dijkstra.search(graph, new Query(sources, graph.station(arrival.stationId()),
                arrival.arrival(), until - arrival.arrival(), boardingsLeft, true, graph.departure(missed),
                graph.station(journey.destinationId())));
        JourneySearch search = new JourneySearch(graph, true, arrival.stationId(), arrival.arrival(), result);
        return search.reaches(journey.destinationId())
                ? Optional.of(search.journey(journey.destinationId())) : Optional.empty();
    }

    /** About how much memory the graph takes, not counting what belongs to the timetable. */
    public long estimatedBytes() {
        return graph.estimatedBytes();
    }

    private void requireValid(String stationId, int from, int until, int maxChanges) {
        if (!stationIds.contains(stationId)) {
            throw new IllegalArgumentException("Unknown station " + stationId);
        }
        if (until < from) {
            throw new IllegalArgumentException("The window must not end before it starts");
        }
        if (until > latest) {
            throw new IllegalArgumentException("The window ends after the last train in this graph may start");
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
