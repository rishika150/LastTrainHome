package com.lasttrainhome.planning;

import com.lasttrainhome.routing.GraphRouter;
import com.lasttrainhome.routing.JourneySearch;
import com.lasttrainhome.transit.Station;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;

/** The searches for everyone in a group, and the stations ranked from them without building journeys. */
final class GroupSearch {

    /** Longest meeting, then the fairest, then the fewest changes, then the station ID. */
    private static final Comparator<Overlap> BEST_FIRST =
            Comparator.comparingInt(Overlap::durationSeconds).reversed()
                    .thenComparingInt(Overlap::longestReservedSeconds)
                    .thenComparingInt(Overlap::totalChanges)
                    .thenComparing(overlap -> overlap.station().id());

    private final GraphRouter router;
    private final List<Station> stations;
    private final List<PersonSearch> people;

    GroupSearch(GraphRouter router, List<Station> stations, List<Participant> participants) {
        this(participants.stream().map(person -> search(router, person)).toList(), router, stations);
    }

    private GroupSearch(List<PersonSearch> people, GraphRouter router, List<Station> stations) {
        this.router = router;
        this.stations = stations;
        this.people = people;
    }

    /** The same group with one person's window changed. Only that person is searched for again. */
    GroupSearch with(int index, Participant changed) {
        List<PersonSearch> copy = new ArrayList<>(people);
        copy.set(index, search(router, changed));
        return new GroupSearch(copy, router, stations);
    }

    List<PersonSearch> people() {
        return people;
    }

    /** Every station that everyone can use, best first. The shared time can be too short or negative. */
    List<Overlap> rankedStations() {
        return stations.stream().map(this::overlapAt).flatMap(Optional::stream).sorted(BEST_FIRST).toList();
    }

    /** Each person without whom the others would share a usable station. */
    List<String> blockedBy() {
        return IntStream.range(0, people.size())
                .filter(left -> stations.stream().anyMatch(station -> IntStream.range(0, people.size())
                        .allMatch(index -> index == left || people.get(index).canUse(station.id()))))
                .mapToObj(index -> people.get(index).participant().name())
                .toList();
    }

    private Optional<Overlap> overlapAt(Station station) {
        String id = station.id();
        int start = Integer.MIN_VALUE;
        int end = Integer.MAX_VALUE;
        int longestReserved = 0;
        int changes = 0;
        for (PersonSearch person : people) {
            if (!person.canUse(id)) {
                return Optional.empty();
            }
            int arrival = person.outbound().time(id);
            int departure = person.homeward().time(id);
            start = Math.max(start, arrival);
            end = Math.min(end, departure);
            longestReserved = Math.max(longestReserved, arrival - person.participant().availableFrom()
                    + person.participant().homeBy() - departure);
            changes += person.outbound().changes(id) + person.homeward().changes(id);
        }
        return Optional.of(new Overlap(station, start, end, longestReserved, changes));
    }

    private static PersonSearch search(GraphRouter router, Participant person) {
        return new PersonSearch(person,
                router.earliestArrivals(person.originId(), person.availableFrom(), person.homeBy(), person.maxChanges()),
                router.latestDepartures(person.homeId(), person.availableFrom(), person.homeBy(), person.maxChanges()));
    }

    /** One person's best journeys to and from every station. */
    record PersonSearch(Participant participant, JourneySearch outbound, JourneySearch homeward) {

        boolean canUse(String stationId) {
            return outbound.reaches(stationId) && homeward.reaches(stationId);
        }
    }

    /** What a station offers the group. The end is before the start when their visits do not meet. */
    record Overlap(Station station, int start, int end, int longestReservedSeconds, int totalChanges) {

        int durationSeconds() {
            return end - start;
        }
    }
}
