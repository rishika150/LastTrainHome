package com.lasttrainhome.planning;

import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * Why no station works, as far as the timetable shows.
 *
 * @param closest the station with the most shared time, if there is one that everyone can use
 * @param shortfallSeconds how much longer the closest meeting would have to be, if anyone would meet at all
 * @param blockedBy when no station is reachable for everyone, each person without whom the others
 *     would have one
 * @param suggestions the smallest single changes that would work, at most two
 */
public record Obstacle(Optional<Meeting> closest, OptionalInt shortfallSeconds, List<String> blockedBy,
        List<Suggestion> suggestions) {

    public Obstacle {
        blockedBy = List.copyOf(blockedBy);
        suggestions = List.copyOf(suggestions);
    }
}
