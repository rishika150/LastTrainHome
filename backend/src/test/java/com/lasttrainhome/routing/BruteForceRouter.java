package com.lasttrainhome.routing;

import com.lasttrainhome.transit.StopTime;
import com.lasttrainhome.transit.TrainRun;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BinaryOperator;

/**
 * Tries every possible journey directly from the train runs, sharing no code with the graph.
 * The limit on boardings guarantees that it finishes, even when hops take no time.
 */
final class BruteForceRouter {

    /** Of the journeys with the best time and fewest boardings, arrival is the earliest one possible. */
    record Best(int time, int boardings, int arrival) {
    }

    private interface Visitor {
        void arrived(String stationId, int firstDeparture, int arrival, int boardings);
    }

    /** The seconds needed to change between two platforms, or null when the change is not allowed. */
    interface ChangeTime {
        Integer between(String arrivalPlatform, String departurePlatform);
    }

    private final List<TrainRun> runs;
    private final ChangeTime changeTime;

    BruteForceRouter(List<TrainRun> runs, ChangeTime changeTime) {
        this.runs = runs;
        this.changeTime = changeTime;
    }

    Map<String, Best> earliestArrivals(String originId, int from, int until, int maxChanges) {
        Map<String, Best> best = new HashMap<>();
        ride(originId, from, null, until, maxChanges + 1, 0, null, (stationId, first, arrival, boardings) ->
                best.merge(stationId, new Best(arrival, boardings, arrival), (a, b) ->
                        b.time() < a.time() || b.time() == a.time() && b.boardings() < a.boardings() ? b : a));
        best.put(originId, new Best(from, 0, from));
        return best;
    }

    /** Travels forwards from every station, so it does not depend on searching backwards correctly. */
    Map<String, Best> latestDepartures(List<String> stationIds, String homeId, int from, int until, int maxChanges) {
        Map<String, Best> best = new HashMap<>();
        for (String start : stationIds) {
            ride(start, from, null, until, maxChanges + 1, 0, null, (stationId, first, arrival, boardings) -> {
                if (stationId.equals(homeId)) {
                    best.merge(start, new Best(first, boardings, arrival), (a, b) -> BinaryOperator.minBy(
                            Comparator.comparingInt((Best each) -> -each.time())
                                    .thenComparingInt(Best::boardings).thenComparingInt(Best::arrival)).apply(a, b));
                }
            });
        }
        best.put(homeId, new Best(until, 0, until));
        return best;
    }

    /** The arrival is the stop where the last train was left, or null before the first boarding. */
    private void ride(String at, int from, StopTime arrival, int until, int maxBoardings, int boardings,
            Integer first, Visitor visitor) {
        if (boardings == maxBoardings) {
            return;
        }
        for (TrainRun run : runs) {
            List<StopTime> stops = run.stopTimes();
            for (int i = 0; i < stops.size(); i++) {
                StopTime departure = stops.get(i);
                if (!departure.stationId().equals(at) || !departure.canBoard() || !inTime(from, arrival, departure)) {
                    continue;
                }
                int firstDeparture = first == null ? departure.departure() : first;
                for (int j = i + 1; j < stops.size() && stops.get(j).arrival() <= until; j++) {
                    StopTime stop = stops.get(j);
                    if (stop.canAlight()) {
                        visitor.arrived(stop.stationId(), firstDeparture, stop.arrival(), boardings + 1);
                        ride(stop.stationId(), from, stop, until, maxBoardings, boardings + 1, firstDeparture, visitor);
                    }
                }
            }
        }
    }

    private boolean inTime(int from, StopTime arrival, StopTime departure) {
        if (arrival == null) {
            return departure.departure() >= from;
        }
        Integer needed = changeTime.between(arrival.platformId(), departure.platformId());
        return needed != null && departure.departure() - arrival.arrival() >= needed;
    }
}
