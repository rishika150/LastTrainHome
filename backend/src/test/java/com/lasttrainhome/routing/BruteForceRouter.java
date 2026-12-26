package com.lasttrainhome.routing;

import com.lasttrainhome.transit.StopTime;
import com.lasttrainhome.transit.TrainRun;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Tries every possible journey directly from the train runs, sharing no code with the graph.
 * The limit on boardings guarantees that it finishes, even when hops take no time.
 */
final class BruteForceRouter {

    record Best(int time, int boardings) {
    }

    private interface Visitor {
        void arrived(String stationId, int firstDeparture, int arrival, int boardings);
    }

    private final List<TrainRun> runs;

    BruteForceRouter(List<TrainRun> runs) {
        this.runs = runs;
    }

    Map<String, Best> earliestArrivals(String originId, int from, int until, int maxChanges) {
        Map<String, Best> best = new HashMap<>();
        ride(originId, from, until, maxChanges + 1, 0, null, (stationId, first, arrival, boardings) ->
                best.merge(stationId, new Best(arrival, boardings), (a, b) ->
                        b.time() < a.time() || b.time() == a.time() && b.boardings() < a.boardings() ? b : a));
        best.put(originId, new Best(from, 0));
        return best;
    }

    /** Travels forwards from every station, so it does not depend on searching backwards correctly. */
    Map<String, Best> latestDepartures(List<String> stationIds, String homeId, int from, int until, int maxChanges) {
        Map<String, Best> best = new HashMap<>();
        for (String start : stationIds) {
            ride(start, from, until, maxChanges + 1, 0, null, (stationId, first, arrival, boardings) -> {
                if (stationId.equals(homeId)) {
                    best.merge(start, new Best(first, boardings), (a, b) ->
                            b.time() > a.time() || b.time() == a.time() && b.boardings() < a.boardings() ? b : a);
                }
            });
        }
        best.put(homeId, new Best(until, 0));
        return best;
    }

    private void ride(String at, int ready, int until, int maxBoardings, int boardings, Integer first, Visitor visitor) {
        if (boardings == maxBoardings) {
            return;
        }
        for (TrainRun run : runs) {
            List<StopTime> stops = run.stopTimes();
            for (int i = 0; i < stops.size(); i++) {
                if (!stops.get(i).stationId().equals(at) || stops.get(i).departure() < ready) {
                    continue;
                }
                int firstDeparture = first == null ? stops.get(i).departure() : first;
                for (int j = i + 1; j < stops.size() && stops.get(j).arrival() <= until; j++) {
                    StopTime stop = stops.get(j);
                    visitor.arrived(stop.stationId(), firstDeparture, stop.arrival(), boardings + 1);
                    ride(stop.stationId(), stop.arrival(), until, maxBoardings, boardings + 1, firstDeparture, visitor);
                }
            }
        }
    }
}
