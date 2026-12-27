package com.lasttrainhome.planning;

import com.lasttrainhome.planning.GroupSearch.Overlap;
import com.lasttrainhome.planning.Suggestion.Constraint;
import com.lasttrainhome.transit.Timetable;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Looks for the smallest change to one person's window that makes a meeting possible.
 *
 * <p>Every suggestion comes from calculating the plan again. A later deadline does not always help,
 * because there may be no later train, and it can help by more than the time added.
 */
final class SuggestionFinder {

    private static final int STEP = 5 * 60;
    private static final int LARGEST_CHANGE = 30 * 60;
    private static final int MOST_SUGGESTIONS = 2;

    private final Timetable timetable;
    private final LocalDate travelDate;
    private final GroupSearch group;
    private final int minimumSeconds;

    SuggestionFinder(Timetable timetable, LocalDate travelDate, GroupSearch group, int minimumSeconds) {
        this.timetable = timetable;
        this.travelDate = travelDate;
        this.group = group;
        this.minimumSeconds = minimumSeconds;
    }

    /** Smallest changes first, then in the order of the people in the request. */
    List<Suggestion> find() {
        List<Option> options = helpfulOptions();
        List<Suggestion> suggestions = new ArrayList<>();
        for (int change = STEP; change <= LARGEST_CHANGE; change += STEP) {
            for (Option option : List.copyOf(options)) {
                Optional<Suggestion> suggestion = change <= option.largestChange() ? tryChange(option, change) : Optional.empty();
                if (suggestion.isPresent()) {
                    suggestions.add(suggestion.get());
                    // A larger change to the same time would only repeat this suggestion.
                    options.remove(option);
                    if (suggestions.size() == MOST_SUGGESTIONS) {
                        return suggestions;
                    }
                }
            }
        }
        return suggestions;
    }

    /**
     * Tries only the largest change to each time. A wider window allows every journey that a narrower
     * one does, so if the largest change does not work, no smaller one can.
     */
    private List<Option> helpfulOptions() {
        List<Option> options = new ArrayList<>();
        for (int person = 0; person < group.people().size(); person++) {
            for (Constraint constraint : Constraint.values()) {
                int largest = largestChange(person, constraint);
                Option option = new Option(person, constraint, largest);
                if (largest > 0 && tryChange(option, largest).isPresent()) {
                    options.add(option);
                }
            }
        }
        return options;
    }

    private int largestChange(int person, Constraint constraint) {
        for (int change = LARGEST_CHANGE; change > 0; change -= STEP) {
            if (isAllowed(group.people().get(person).participant(), constraint, change)) {
                return change;
            }
        }
        return 0;
    }

    /** The new window must stay valid, and must not start to rely on dates without a timetable. */
    private boolean isAllowed(Participant person, Constraint constraint, int change) {
        boolean earlier = constraint == Constraint.AVAILABLE_EARLIER;
        int from = person.availableFrom() - (earlier ? change : 0);
        int until = person.homeBy() + (earlier ? 0 : change);
        return from >= 0 && until - from <= Timetable.SECONDS_PER_DAY
                && (timetable.coversWindow(travelDate, from, until)
                        || !timetable.coversWindow(travelDate, person.availableFrom(), person.homeBy()));
    }

    private Optional<Suggestion> tryChange(Option option, int change) {
        Participant person = group.people().get(option.person()).participant();
        boolean earlier = option.constraint() == Constraint.AVAILABLE_EARLIER;
        int original = earlier ? person.availableFrom() : person.homeBy();
        int suggested = earlier ? original - change : original + change;
        Participant changed = new Participant(person.name(), person.originId(), person.homeId(),
                earlier ? suggested : person.availableFrom(), earlier ? person.homeBy() : suggested, person.maxChanges());

        List<Overlap> ranked = group.with(option.person(), changed).rankedStations();
        if (ranked.isEmpty() || ranked.getFirst().durationSeconds() < minimumSeconds) {
            return Optional.empty();
        }
        Overlap best = ranked.getFirst();
        return Optional.of(new Suggestion(
                person.name(), option.constraint(), original, suggested, best.station(), best.start(), best.end()));
    }

    /** One time that could change, and by how much at most. */
    private record Option(int person, Constraint constraint, int largestChange) {
    }
}
