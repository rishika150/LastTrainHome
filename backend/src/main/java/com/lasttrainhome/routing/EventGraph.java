package com.lasttrainhome.routing;

import com.lasttrainhome.transit.StopTime;
import com.lasttrainhome.transit.TrainRun;
import com.lasttrainhome.transit.TransferRules;
import com.lasttrainhome.transit.TransferRules.Walk;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.IntStream;

/**
 * A time-expanded graph of the trains available on one travel date.
 *
 * <p>A hop is one train travelling between two consecutive stops. Each hop has two vertices:
 * <ul>
 *   <li><b>wait</b>: on the platform at the moment the hop's train departs;
 *   <li><b>arrive</b>: on board as the train reaches the next stop.
 * </ul>
 *
 * <p>Four kinds of edge connect them, and each takes the time between its two vertices:
 * <ul>
 *   <li>board: a wait vertex to the arrive vertex of the same hop;
 *   <li>stay: an arrive vertex to the same train's next arrive vertex;
 *   <li>change: an arrive vertex to the first departure that can be caught on a platform, after
 *       the walk there and the group's buffer;
 *   <li>wait: a wait vertex to the next departure from the same platform.
 * </ul>
 *
 * <p>Every platform has its own line of wait vertices, and no edge joins two lines. The only way
 * onto a platform during a journey is a change edge, which has already allowed for the walk.
 *
 * <p>The graph never changes after construction and can be shared between searches.
 */
final class EventGraph {

    private static final int NONE = -1;

    private static final Comparator<Hop> BY_PLATFORM_THEN_DEPARTURE =
            Comparator.comparing((Hop hop) -> hop.from().platformId())
                    .thenComparingInt(hop -> hop.from().departure())
                    .thenComparing(hop -> hop.run().tripId())
                    .thenComparing(hop -> hop.run().serviceDate())
                    .thenComparingInt(Hop::stopIndex);

    /** Sorted by platform and departure. Hop h has wait vertex h and arrive vertex h + hops.size(). */
    private final List<Hop> hops;
    /** The same train's next hop, or NONE. */
    private final int[] nextHop;
    private final Map<String, Block> waitsByPlatform;
    /** The platforms at each station that trains leave from. */
    private final Map<String, Set<String>> platformsByStation;
    private final int[] times;
    private final TransferRules transfers;
    private final int bufferSeconds;
    private final Edges outgoing;
    private final Edges incoming;

    EventGraph(List<TrainRun> runs, TransferRules transfers, int bufferSeconds) {
        this.transfers = transfers;
        this.bufferSeconds = bufferSeconds;
        List<Hop> inTravelOrder = new ArrayList<>();
        for (TrainRun run : runs) {
            for (int stop = 0; stop + 1 < run.stopTimes().size(); stop++) {
                inTravelOrder.add(new Hop(run, stop));
            }
        }
        int[] sorted = IntStream.range(0, inTravelOrder.size()).boxed()
                .sorted(Comparator.comparing(inTravelOrder::get, BY_PLATFORM_THEN_DEPARTURE))
                .mapToInt(Integer::intValue)
                .toArray();
        hops = IntStream.of(sorted).mapToObj(inTravelOrder::get).toList();
        nextHop = nextHops(sorted);

        times = new int[2 * hops.size()];
        waitsByPlatform = new HashMap<>();
        platformsByStation = new HashMap<>();
        for (int hop = 0; hop < hops.size(); hop++) {
            StopTime from = hops.get(hop).from();
            times[waitVertex(hop)] = from.departure();
            times[arriveVertex(hop)] = hops.get(hop).to().arrival();
            waitsByPlatform.merge(from.platformId(), new Block(hop, hop + 1),
                    (block, next) -> new Block(block.start(), next.end()));
            platformsByStation.computeIfAbsent(from.stationId(), id -> new TreeSet<>()).add(from.platformId());
        }

        EdgeList edges = connect();
        outgoing = edges.groupBy(edges.from, edges.to, times.length);
        incoming = edges.groupBy(edges.to, edges.from, times.length);
    }

    /** Shares the sorted events of another graph. Only its edges depend on the buffer. */
    private EventGraph(EventGraph other, int bufferSeconds) {
        hops = other.hops;
        nextHop = other.nextHop;
        waitsByPlatform = other.waitsByPlatform;
        platformsByStation = other.platformsByStation;
        times = other.times;
        transfers = other.transfers;
        this.bufferSeconds = bufferSeconds;
        EdgeList edges = connect();
        outgoing = edges.groupBy(edges.from, edges.to, times.length);
        incoming = edges.groupBy(edges.to, edges.from, times.length);
    }

    EventGraph withBuffer(int bufferSeconds) {
        return new EventGraph(this, bufferSeconds);
    }

    private int[] nextHops(int[] sorted) {
        int[] position = new int[sorted.length];
        for (int hop = 0; hop < sorted.length; hop++) {
            position[sorted[hop]] = hop;
        }
        int[] next = new int[sorted.length];
        for (int hop = 0; hop < sorted.length; hop++) {
            // In travel order, a train's next hop directly follows the current one.
            next[hop] = hops.get(hop).hasNext() ? position[sorted[hop] + 1] : NONE;
        }
        return next;
    }

    private EdgeList connect() {
        EdgeList edges = new EdgeList(4 * hops.size());
        for (int hop = 0; hop < hops.size(); hop++) {
            StopTime from = hops.get(hop).from();
            // Without this edge the wait vertex only leads on to later departures.
            if (from.canBoard()) {
                edges.add(waitVertex(hop), arriveVertex(hop), true);
            }
            if (hop + 1 < waitsByPlatform.get(from.platformId()).end()) {
                edges.add(waitVertex(hop), waitVertex(hop + 1), false);
            }
            if (nextHop[hop] != NONE) {
                edges.add(arriveVertex(hop), arriveVertex(nextHop[hop]), false);
            }
            if (hops.get(hop).to().canAlight()) {
                for (int departure : connections(hops.get(hop).to(), 0)) {
                    edges.add(arriveVertex(hop), departure, false);
                }
            }
        }
        return edges;
    }

    /**
     * The first departure from each platform that can be reached by changing trains after an arrival,
     * and that does not leave before the given time.
     */
    int[] connections(StopTime arrival, int notBefore) {
        List<Integer> departures = new ArrayList<>();
        for (String platformId : platformsByStation.getOrDefault(arrival.stationId(), Set.of())) {
            Optional<Walk> walk = transfers.walk(arrival.platformId(), platformId);
            if (walk.isPresent()) {
                int ready = arrival.arrival() + walk.get().seconds() + bufferSeconds;
                int departure = firstWait(platformId, Math.max(ready, notBefore));
                if (departure != NONE) {
                    departures.add(departure);
                }
            }
        }
        return departures.stream().mapToInt(Integer::intValue).toArray();
    }

    /** The event of boarding a ride. */
    int departure(Ride ride) {
        StopTime boarding = ride.boarding();
        int vertex = firstWait(boarding.platformId(), boarding.departure());
        while (!hop(vertex).run().tripId().equals(ride.tripId())
                || !hop(vertex).run().serviceDate().equals(ride.serviceDate())
                || !hop(vertex).from().equals(boarding)) {
            vertex++;
        }
        return vertex;
    }

    /** The first departure from each platform of a station at or after a time. */
    int[] firstWaits(String stationId, int time) {
        return platformsByStation.getOrDefault(stationId, Set.of()).stream()
                .mapToInt(platformId -> firstWait(platformId, time))
                .filter(vertex -> vertex != NONE)
                .toArray();
    }

    /** The first departure from a platform at or after a time, or NONE. */
    private int firstWait(String platformId, int time) {
        Block block = waitsByPlatform.get(platformId);
        int low = block.start();
        int high = block.end();
        while (low < high) {
            int middle = (low + high) >>> 1;
            if (times[waitVertex(middle)] < time) {
                low = middle + 1;
            } else {
                high = middle;
            }
        }
        return low < block.end() ? waitVertex(low) : NONE;
    }

    /** Every arrival between two times, both included, where passengers can get off at a station. */
    int[] arrivals(String stationId, int from, int until) {
        return IntStream.range(0, hops.size())
                .filter(hop -> hops.get(hop).to().stationId().equals(stationId))
                .map(this::arriveVertex)
                .filter(this::canAlight)
                .filter(vertex -> times[vertex] >= from && times[vertex] <= until)
                .toArray();
    }

    /** Whether this is an arrival where passengers can get off. */
    boolean canAlight(int vertex) {
        return isArrival(vertex) && hop(vertex).to().canAlight();
    }

    /** Whether this is a departure that passengers can board. */
    boolean canBoard(int vertex) {
        return !isArrival(vertex) && hop(vertex).from().canBoard();
    }

    boolean isArrival(int vertex) {
        return vertex >= hops.size();
    }

    /** The stop where the event happens. */
    StopTime stop(int vertex) {
        return isArrival(vertex) ? hop(vertex).to() : hop(vertex).from();
    }

    /** The position of the event's stop within its train's stops. */
    int stopIndex(int vertex) {
        return isArrival(vertex) ? hop(vertex).stopIndex() + 1 : hop(vertex).stopIndex();
    }

    TrainRun train(int vertex) {
        return hop(vertex).run();
    }

    TransferRules transfers() {
        return transfers;
    }

    int[] times() {
        return times;
    }

    Edges outgoing() {
        return outgoing;
    }

    Edges incoming() {
        return incoming;
    }

    private Hop hop(int vertex) {
        return hops.get(isArrival(vertex) ? vertex - hops.size() : vertex);
    }

    private int waitVertex(int hop) {
        return hop;
    }

    private int arriveVertex(int hop) {
        return hop + hops.size();
    }

    private record Hop(TrainRun run, int stopIndex) {

        StopTime from() {
            return run.stopTimes().get(stopIndex);
        }

        StopTime to() {
            return run.stopTimes().get(stopIndex + 1);
        }

        boolean hasNext() {
            return stopIndex + 2 < run.stopTimes().size();
        }
    }

    /** A platform's departures, from start up to but not including end. */
    private record Block(int start, int end) {
    }

    /**
     * Edges grouped by vertex. The edges of vertex v are at positions start[v] up to but not
     * including start[v + 1]. Plain arrays avoid creating an object for every edge.
     */
    record Edges(int[] start, int[] neighbour, boolean[] boards) {
    }

    private static final class EdgeList {

        private int[] from;
        private int[] to;
        private boolean[] boards;
        private int size;

        EdgeList(int capacity) {
            from = new int[capacity];
            to = new int[capacity];
            boards = new boolean[capacity];
        }

        void add(int source, int target, boolean boarding) {
            if (size == from.length) {
                int capacity = 2 * size;
                from = Arrays.copyOf(from, capacity);
                to = Arrays.copyOf(to, capacity);
                boards = Arrays.copyOf(boards, capacity);
            }
            from[size] = source;
            to[size] = target;
            boards[size++] = boarding;
        }

        Edges groupBy(int[] key, int[] other, int vertexCount) {
            int[] start = new int[vertexCount + 1];
            for (int edge = 0; edge < size; edge++) {
                start[key[edge] + 1]++;
            }
            for (int vertex = 0; vertex < vertexCount; vertex++) {
                start[vertex + 1] += start[vertex];
            }
            int[] next = start.clone();
            int[] neighbour = new int[size];
            boolean[] grouped = new boolean[size];
            for (int edge = 0; edge < size; edge++) {
                int slot = next[key[edge]]++;
                neighbour[slot] = other[edge];
                grouped[slot] = boards[edge];
            }
            return new Edges(start, neighbour, grouped);
        }
    }
}
