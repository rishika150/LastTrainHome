package com.lasttrainhome.routing;

import com.lasttrainhome.transit.StopTime;
import com.lasttrainhome.transit.TrainRun;
import com.lasttrainhome.transit.TransferRules.Walk;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

/**
 * The result of one search: the best time for every station, and the journeys behind those times.
 *
 * <p>Journeys are built only when asked for. Until then the search keeps one link per event.
 */
public final class JourneySearch {

    private final EventGraph graph;
    private final boolean forwards;
    private final String startId;
    private final int startTime;
    /** The event where each reachable station's journey ends or, searching backwards, begins. */
    private final Map<String, Event> eventByStation = new HashMap<>();
    /** The neighbouring event on the best path, one step closer to the start of the search. */
    private final int[] previous;

    JourneySearch(EventGraph graph, boolean forwards, String startId, int startTime, Dijkstra.Result result) {
        this.graph = graph;
        this.forwards = forwards;
        this.startId = startId;
        this.startTime = startTime;
        previous = result.previous();
        // Events are settled nearest first, so a station's first arrival is its earliest and,
        // searching backwards, its first departure is its latest.
        for (int vertex : result.settled()) {
            if (forwards ? graph.canAlight(vertex) : graph.canBoard(vertex)) {
                eventByStation.computeIfAbsent(
                        graph.stop(vertex).stationId(), id -> new Event(vertex, result.boardings()[vertex]));
            }
        }
        eventByStation.remove(startId);
    }

    public boolean reaches(String stationId) {
        return stationId.equals(startId) || eventByStation.containsKey(stationId);
    }

    /** The earliest arrival at a reachable station or, searching backwards, the latest departure from it. */
    public int time(String stationId) {
        return stationId.equals(startId) ? startTime : graph.times()[event(stationId).vertex()];
    }

    /** How often the journey to or from a reachable station changes trains. */
    public int changes(String stationId) {
        return stationId.equals(startId) ? 0 : event(stationId).boardings() - 1;
    }

    /** The whole journey to a reachable station or, searching backwards, from it to home. */
    public Journey journey(String stationId) {
        if (stationId.equals(startId)) {
            return Journey.stayingPut(startId, startTime);
        }
        List<Ride> rides = rides(path(event(stationId).vertex()));
        List<Change> changes = new ArrayList<>();
        for (int i = 1; i < rides.size(); i++) {
            changes.add(change(rides.get(i - 1).alighting(), rides.get(i).boarding()));
        }
        return new Journey(forwards ? startId : stationId, forwards ? stationId : startId,
                rides.getFirst().boarding().departure(), rides.getLast().alighting().arrival(), rides, changes);
    }

    private Event event(String stationId) {
        Event event = eventByStation.get(stationId);
        if (event == null) {
            throw new IllegalArgumentException("No journey was found for station " + stationId);
        }
        return event;
    }

    /** The events of a journey in the order they happen. */
    private int[] path(int vertex) {
        int[] path = IntStream.iterate(vertex, v -> v != Dijkstra.NONE, v -> previous[v]).toArray();
        // Links lead towards the start of the search, so only a backward search is already in order.
        return forwards ? IntStream.range(0, path.length).map(i -> path[path.length - 1 - i]).toArray() : path;
    }

    /** Joins consecutive arrivals on one train into a single ride. */
    private List<Ride> rides(int[] path) {
        List<Ride> rides = new ArrayList<>();
        int boardingStop = 0;
        for (int i = 0; i < path.length; i++) {
            if (!graph.isArrival(path[i])) {
                continue;
            }
            if (!graph.isArrival(path[i - 1])) {
                boardingStop = graph.stopIndex(path[i - 1]);
            }
            if (i + 1 == path.length || !graph.isArrival(path[i + 1])) {
                TrainRun run = graph.train(path[i]);
                rides.add(new Ride(run.tripId(), run.serviceDate(),
                        run.stopTimes().subList(boardingStop, graph.stopIndex(path[i]) + 1)));
            }
        }
        return rides;
    }

    private Change change(StopTime arrival, StopTime departure) {
        Walk walk = graph.transfers().walk(arrival.platformId(), departure.platformId()).orElseThrow();
        int waiting = departure.departure() - arrival.arrival() - walk.seconds();
        return new Change(arrival.stationId(), walk.seconds(), waiting, walk.assumed());
    }

    private record Event(int vertex, int boardings) {
    }
}
