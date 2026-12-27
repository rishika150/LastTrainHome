package com.lasttrainhome.planning;

import com.lasttrainhome.planning.Suggestion.Constraint;
import com.lasttrainhome.routing.BruteForceRouter;
import com.lasttrainhome.routing.BruteForceRouter.Best;
import com.lasttrainhome.transit.Station;
import com.lasttrainhome.transit.Timetable;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Works out the same answers as the planner in the most direct way: by trying every journey, every
 * station and every change to a time window. It uses none of the planner's code or shortcuts.
 */
final class ExhaustivePlanner {

    /** A usable station and everything that decides its rank. */
    record Option(String stationId, int start, int end, int reserved, int changes) {

        int duration() {
            return end - start;
        }
    }

    record Change(String person, Constraint constraint, int from, int to, String stationId, int start, int end) {
    }

    private record Person(Map<String, Best> outbound, Map<String, Best> homeward) {
    }

    private final Timetable timetable;
    private final LocalDate date;
    private final List<String> stationIds;
    private final BruteForceRouter router;

    ExhaustivePlanner(Timetable timetable, LocalDate date, int buffer) {
        this.timetable = timetable;
        this.date = date;
        stationIds = timetable.stations().stream().map(Station::id).toList();
        router = new BruteForceRouter(timetable.runsFor(date), (arrival, departure) ->
                timetable.transfers().walk(arrival, departure).map(walk -> walk.seconds() + buffer).orElse(null));
    }

    BruteForceRouter router() {
        return router;
    }

    /** Every station that everyone can use, best first. */
    List<Option> options(List<Participant> people) {
        return options(people, people.stream().map(this::search).toList());
    }

    List<String> blockedBy(List<Participant> people) {
        List<Person> searches = people.stream().map(this::search).toList();
        List<String> blockedBy = new ArrayList<>();
        for (int left = 0; left < people.size(); left++) {
            List<Participant> others = new ArrayList<>(people);
            List<Person> otherSearches = new ArrayList<>(searches);
            others.remove(left);
            otherSearches.remove(left);
            if (!options(others, otherSearches).isEmpty()) {
                blockedBy.add(people.get(left).name());
            }
        }
        return blockedBy;
    }

    /** The first two successful changes, trying every size in turn for every person and both times. */
    List<Change> changes(List<Participant> people, int minimum) {
        List<Person> searches = people.stream().map(this::search).toList();
        List<Change> found = new ArrayList<>();
        for (int minutes = 5; minutes <= 30; minutes += 5) {
            for (int i = 0; i < people.size(); i++) {
                for (Constraint constraint : List.of(Constraint.AVAILABLE_EARLIER, Constraint.HOME_LATER)) {
                    Participant person = people.get(i);
                    int from = person.availableFrom() - (constraint == Constraint.AVAILABLE_EARLIER ? minutes * 60 : 0);
                    int until = person.homeBy() + (constraint == Constraint.HOME_LATER ? minutes * 60 : 0);
                    boolean repeated = found.stream().anyMatch(change ->
                            change.person().equals(person.name()) && change.constraint() == constraint);
                    boolean reachesUnknownDates = !timetable.coversWindow(date, from, until)
                            && timetable.coversWindow(date, person.availableFrom(), person.homeBy());
                    if (repeated || from < 0 || until - from > 24 * 3600 || reachesUnknownDates || found.size() == 2) {
                        continue;
                    }
                    Participant changed = new Participant(
                            person.name(), person.originId(), person.homeId(), from, until, person.maxChanges());
                    List<Participant> group = new ArrayList<>(people);
                    group.set(i, changed);
                    List<Person> groupSearches = new ArrayList<>(searches);
                    groupSearches.set(i, search(changed));
                    Optional<Option> best = options(group, groupSearches).stream().findFirst()
                            .filter(option -> option.duration() >= minimum);
                    boolean earlier = constraint == Constraint.AVAILABLE_EARLIER;
                    best.ifPresent(option -> found.add(new Change(person.name(), constraint,
                            earlier ? person.availableFrom() : person.homeBy(), earlier ? from : until,
                            option.stationId(), option.start(), option.end())));
                }
            }
        }
        return found;
    }

    private Person search(Participant person) {
        return new Person(
                router.earliestArrivals(person.originId(), person.availableFrom(), person.homeBy(), person.maxChanges()),
                router.latestDepartures(stationIds, person.homeId(), person.availableFrom(), person.homeBy(), person.maxChanges()));
    }

    private List<Option> options(List<Participant> people, List<Person> searches) {
        List<Option> options = new ArrayList<>();
        for (String id : stationIds) {
            if (searches.stream().allMatch(each -> each.outbound().containsKey(id) && each.homeward().containsKey(id))) {
                int start = searches.stream().mapToInt(each -> each.outbound().get(id).time()).max().orElseThrow();
                int end = searches.stream().mapToInt(each -> each.homeward().get(id).time()).min().orElseThrow();
                int reserved = 0;
                int changes = 0;
                for (int i = 0; i < people.size(); i++) {
                    Best there = searches.get(i).outbound().get(id);
                    Best back = searches.get(i).homeward().get(id);
                    reserved = Math.max(reserved, there.time() - people.get(i).availableFrom()
                            + people.get(i).homeBy() - back.time());
                    changes += Math.max(0, there.boardings() - 1) + Math.max(0, back.boardings() - 1);
                }
                options.add(new Option(id, start, end, reserved, changes));
            }
        }
        options.sort(Comparator.comparingInt((Option option) -> -option.duration())
                .thenComparingInt(Option::reserved).thenComparingInt(Option::changes).thenComparing(Option::stationId));
        return options;
    }
}
