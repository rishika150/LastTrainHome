package com.lasttrainhome.routing;

import com.lasttrainhome.transit.StopTime;
import com.lasttrainhome.transit.TrainRun;
import com.lasttrainhome.transit.TransferRules.Walk;
import java.util.ArrayList;
import java.util.List;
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
    /**
     * For each station, the events of its best journey, beginning at that station, or null. Only these
     * are kept, because the search's own arrays are as large as the graph.
     */
    private final int[][] paths;
    private final int[] boardings;

    JourneySearch(EventGraph graph, boolean forwards, String startId, int startTime, Dijkstra.Result result) {
        this.graph = graph;
        this.forwards = forwards;
        this.startId = startId;
        this.startTime = startTime;
        paths = new int[graph.stationCount()][];
        boardings = new int[graph.stationCount()];
        for (int station = 0; station < paths.length; station++) {
            int event = result.eventOfStation()[station];
            if (event != Dijkstra.NONE) {
                paths[station] = IntStream.iterate(event, v -> v != Dijkstra.NONE, v -> result.previous()[v]).toArray();
                boardings[station] = result.boardings(event);
            }
        }
    }

    public boolean reaches(String stationId) {
        return stationId.equals(startId) || find(stationId) != Dijkstra.NONE;
    }

    /** The earliest arrival at a reachable station or, searching backwards, the latest departure from it. */
    public int time(String stationId) {
        return stationId.equals(startId) ? startTime : graph.times()[paths[station(stationId)][0]];
    }

    /** How often the journey to or from a reachable station changes trains. */
    public int changes(String stationId) {
        return stationId.equals(startId) ? 0 : boardings[station(stationId)] - 1;
    }

    /** About how much memory the result takes, not counting the graph. */
    public long estimatedBytes() {
        long bytes = 64;
        for (int[] path : paths) {
            // A reference, a number of boardings, and an array with its header.
            bytes += 8 + (path == null ? 0 : 16 + 4L * path.length);
        }
        return bytes;
    }

    /** The whole journey to a reachable station or, searching backwards, from it to home. */
    public Journey journey(String stationId) {
        if (stationId.equals(startId)) {
            return Journey.stayingPut(startId, startTime);
        }
        List<Ride> rides = rides(inOrderOfTravel(paths[station(stationId)]));
        List<Change> changes = new ArrayList<>();
        for (int i = 1; i < rides.size(); i++) {
            changes.add(change(rides.get(i - 1).alighting(), rides.get(i).boarding()));
        }
        return new Journey(forwards ? startId : stationId, forwards ? stationId : startId,
                rides.getFirst().boarding().departure(), rides.getLast().alighting().arrival(), rides, changes);
    }

    /** The position of a reachable station in the graph's list, or NONE. */
    private int find(String stationId) {
        int station = graph.station(stationId);
        return station == Dijkstra.NONE || paths[station] == null ? Dijkstra.NONE : station;
    }

    private int station(String stationId) {
        int station = find(stationId);
        if (station == Dijkstra.NONE) {
            throw new IllegalArgumentException("No journey was found for station " + stationId);
        }
        return station;
    }

    /** Paths lead towards the start of the search, so only those of a backward search are in order. */
    private int[] inOrderOfTravel(int[] path) {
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
}
