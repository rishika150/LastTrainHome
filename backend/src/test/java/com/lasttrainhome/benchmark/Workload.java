package com.lasttrainhome.benchmark;

import com.lasttrainhome.planning.MeetingPlanner;
import com.lasttrainhome.planning.MeetingResult;
import com.lasttrainhome.planning.MeetingResult.Outcome;
import com.lasttrainhome.planning.Participant;
import com.lasttrainhome.transit.Station;
import com.lasttrainhome.transit.TimetableSnapshot;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Seeded groups for measurements. Groups are chosen only by the kind of answer they get, never by
 * how long it takes.
 */
public final class Workload {

    public static final int BUFFER_SECONDS = 2 * 60;

    public enum Scenario {
        /** An evening with at least one possible meeting. */
        EVENING,
        /** The same groups, asking for ten minutes more than is possible, so that suggestions are tried. */
        TOO_LONG,
        /** From late evening until after midnight. */
        OVERNIGHT
    }

    public record Group(List<Participant> people, int minimumSeconds) {

        public MeetingResult plan(MeetingPlanner planner) {
            return planner.findMeetings(SyntheticNetwork.DATE, people, minimumSeconds, BUFFER_SECONDS);
        }
    }

    private Workload() {
    }

    /** The first groups, counting seeds from zero, that have a possible meeting. */
    public static List<Group> groups(TimetableSnapshot snapshot, Scenario scenario, int people, int maxChanges, int count) {
        MeetingPlanner planner = new MeetingPlanner(snapshot);
        List<Group> groups = new ArrayList<>();
        for (long seed = 0; groups.size() < count; seed++) {
            if (seed == 200) {
                throw new IllegalStateException("Too few groups can meet on this network");
            }
            Group group = new Group(people(snapshot, new Random(seed), scenario, people, maxChanges), 30 * 60);
            MeetingResult result = group.plan(planner);
            if (result.outcome() == Outcome.FOUND) {
                groups.add(scenario == Scenario.TOO_LONG
                        ? new Group(group.people(), result.meetings().getFirst().durationSeconds() + 10 * 60) : group);
            }
        }
        return groups;
    }

    private static List<Participant> people(
            TimetableSnapshot snapshot, Random random, Scenario scenario, int count, int maxChanges) {
        List<Station> stations = snapshot.timetable().stations();
        int from = (scenario == Scenario.OVERNIGHT ? 21 : 17) * 3600;
        int until = (scenario == Scenario.OVERNIGHT ? 24 : 22) * 3600;
        List<Participant> people = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            String origin = stations.get(random.nextInt(stations.size())).id();
            String home = random.nextBoolean() ? origin : stations.get(random.nextInt(stations.size())).id();
            people.add(new Participant("P" + i, origin, home,
                    from + 300 * random.nextInt(13), until + 300 * random.nextInt(19), maxChanges));
        }
        return people;
    }
}
