package com.lasttrainhome.routing;

import com.lasttrainhome.transit.Station;
import com.lasttrainhome.transit.Timetable;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Finds the best times for every station, allowing a limited number of changes.
 *
 * <p>One router serves every participant on a travel date. Times count from midnight on that date.
 * Stations that cannot be reached within the time window are absent from the result.
 *
 * <p>A change needs the walking time between its platforms plus a buffer chosen by the group.
 * Neither applies to the first boarding or to staying on a train.
 */
public final class GraphRouter {

    private static final int MAX_CHANGES = 3;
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

    /** The earliest arrival at each station, using the fewest trains when arrival times are equal. */
    public Map<String, StationTime> earliestArrivals(String originId, int from, int until, int maxChanges) {
        requireValid(originId, from, until, maxChanges);
        Dijkstra.Result result = Dijkstra.search(
                graph.outgoing(), graph.times(), graph.firstWaits(originId, from), from, until - from, maxChanges + 1);
        return firstPerStation(result, true, originId, from);
    }

    /** The latest departure from each station that reaches home in time, using the fewest trains when equal. */
    public Map<String, StationTime> latestDepartures(String homeId, int from, int until, int maxChanges) {
        requireValid(homeId, from, until, maxChanges);
        Dijkstra.Result result = Dijkstra.search(
                graph.incoming(), graph.times(), graph.arrivals(homeId, from, until), until, until - from, maxChanges + 1);
        return firstPerStation(result, false, homeId, until);
    }

    /**
     * Events are settled nearest first, so a station's first arrival is its earliest and, searching
     * backwards, its first departure is its latest.
     */
    private Map<String, StationTime> firstPerStation(
            Dijkstra.Result result, boolean arrivals, String startId, int startTime) {
        Map<String, StationTime> best = new HashMap<>();
        best.put(startId, new StationTime(startTime, 0, Optional.empty()));
        for (int vertex : result.settled()) {
            if (arrivals ? graph.canAlight(vertex) : graph.canBoard(vertex)) {
                best.computeIfAbsent(graph.stationId(vertex), id -> new StationTime(
                        graph.times()[vertex], result.fewestBoardings()[vertex], Optional.of(graph.train(vertex))));
            }
        }
        return best;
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
