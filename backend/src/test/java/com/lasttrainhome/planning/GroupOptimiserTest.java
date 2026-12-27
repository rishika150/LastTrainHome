package com.lasttrainhome.planning;

import static com.lasttrainhome.TestTimetables.DATE;
import static com.lasttrainhome.TestTimetables.snapshot;
import static com.lasttrainhome.TestTimetables.timetable;
import static com.lasttrainhome.TestTimetables.trip;
import static com.lasttrainhome.TestTimetables.tripOn;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lasttrainhome.JourneyChecker;
import com.lasttrainhome.planning.MeetingResult.Outcome;
import com.lasttrainhome.planning.Suggestion.Constraint;
import com.lasttrainhome.routing.BruteForceRouter.Best;
import com.lasttrainhome.routing.Ride;
import com.lasttrainhome.transit.FeedInfo;
import com.lasttrainhome.transit.Service;
import com.lasttrainhome.transit.ServiceTime;
import com.lasttrainhome.transit.Station;
import com.lasttrainhome.transit.StopTime;
import com.lasttrainhome.transit.Timetable;
import com.lasttrainhome.transit.Trip;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Random;
import java.util.Set;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/** Checks ranking, reasons for failure, suggested changes and missed connections. */
class GroupOptimiserTest {

    private static final int MINUTE = 60;

    // ---- Ranking ----

    @Test
    void equalMeetingsPreferTheOneThatIsFairest() {
        // Both stations give 10:30 to 11:30. At A everyone arrives and leaves exactly then. At B each
        // person has ten minutes more, so the most that anyone reserves is smaller.
        Timetable timetable = timetable(
                trip("PA", "X 10:10:00", "A 10:30:00"), trip("AP", "A 11:30:00", "X 11:50:00"),
                trip("QA", "Y 10:10:00", "A 10:30:00"), trip("AQ", "A 11:30:00", "Y 11:50:00"),
                trip("PB", "X 10:05:00", "B 10:20:00"), trip("BP", "B 11:30:00", "X 11:50:00"),
                trip("QB", "Y 10:10:00", "B 10:30:00"), trip("BQ", "B 11:40:00", "Y 11:55:00"));
        List<Meeting> meetings = plan(timetable, 30, person("P", "X"), person("Q", "Y")).meetings();

        assertEquals(List.of("B", "A"), ids(meetings));
        assertEquals(60 * MINUTE, meetings.getFirst().durationSeconds());
        assertEquals(50 * MINUTE, meetings.getFirst().longestReservedSeconds());
        assertEquals(60 * MINUTE, meetings.getLast().longestReservedSeconds());
    }

    @Test
    void equallyFairMeetingsPreferFewerChanges() {
        Timetable timetable = timetable(
                trip("A1", "X 10:10:00", "C 10:15:00"), trip("A2", "C 10:20:00", "A 10:30:00"), trip("A3", "A 11:30:00", "X 11:50:00"),
                trip("B1", "X 10:10:00", "B 10:30:00"), trip("B2", "B 11:30:00", "X 11:50:00"));
        List<Meeting> meetings = plan(timetable, 60, person("P", "X"), person("Q", "X")).meetings().stream()
                .filter(meeting -> Set.of("A", "B").contains(meeting.station().id())).toList();

        assertEquals(List.of("B", "A"), ids(meetings));
        assertEquals(meetings.getFirst().longestReservedSeconds(), meetings.getLast().longestReservedSeconds());
        assertEquals(0, meetings.getFirst().totalChanges());
        assertEquals(2, meetings.getLast().totalChanges());
    }

    @Test
    void aLongerMeetingWinsEvenWhenItIsLessFair() {
        Timetable timetable = timetable(
                trip("PA", "X 10:10:00", "A 10:30:00"), trip("AP", "A 11:31:00", "X 11:50:00"),
                trip("PB", "X 10:05:00", "B 10:06:00"), trip("BP", "B 11:55:00", "X 11:59:00"),
                trip("QA", "Y 10:10:00", "A 10:30:00"), trip("AQ", "A 11:31:00", "Y 11:50:00"),
                trip("QB", "Y 10:10:00", "B 10:55:00"), trip("BQ", "B 11:55:00", "Y 11:59:00"));

        assertEquals(List.of("A", "B"), ids(plan(timetable, 30, person("P", "X"), person("Q", "Y")).meetings()));
    }

    @Test
    void reservedTimeIsNotTheSameAsTravelTime() {
        Meeting meeting = plan(outAndBack(), 60, person("P", "M"), person("Q", "X")).meetings().getFirst();
        Itinerary traveller = meeting.itineraries().getLast();

        assertEquals("M", meeting.station().id());
        assertEquals(List.of("Q"), meeting.startSetBy());
        assertEquals(List.of("Q"), meeting.endSetBy());
        // On trains for 40 minutes, but 60 minutes of the window are lost with the waiting around them.
        assertEquals(40 * MINUTE, traveller.outbound().durationSeconds() + traveller.homeward().durationSeconds());
        assertEquals(20 * MINUTE + 40 * MINUTE, traveller.reservedSeconds());
        assertEquals(0, meeting.itineraries().getFirst().reservedSeconds());
    }

    @Test
    void severalPeopleCanSetTheSameLimit() {
        Meeting meeting = plan(outAndBack(), 60, person("P", "M"), person("Q", "X"), person("R", "X")).meetings().getFirst();

        assertEquals(List.of("Q", "R"), meeting.startSetBy());
    }

    @Test
    void originAndHomeCanBeDifferent() {
        Timetable timetable = timetable(
                trip("COLLEGE", "C 10:00:00", "M 10:15:00"), trip("HOME", "M 11:45:00", "H 11:58:00"));
        Participant student = new Participant("S", "C", "H", at("10:00:00"), at("12:00:00"), 0);
        Meeting meeting = plan(timetable, 60, student, person("P", "M")).meetings().getFirst();

        assertEquals("M", meeting.station().id());
        assertEquals("H", meeting.itineraries().getFirst().homeward().destinationId());
    }

    @Test
    void groupsHaveTwoToEightPeopleWithDifferentNames() {
        for (int size : List.of(2, 8)) {
            assertEquals(Outcome.FOUND, plan(outAndBack(), 60, everyoneAtX(size)).outcome());
        }
        for (int size : List.of(0, 1, 9)) {
            assertThrows(IllegalArgumentException.class, () -> plan(outAndBack(), 60, everyoneAtX(size)));
        }
        assertThrows(IllegalArgumentException.class, () -> plan(outAndBack(), 60, person("P", "X"), person("P", "M")));
    }

    // ---- When nothing works ----

    @Test
    void reportsTheClosestStationAndTheShortfall() {
        MeetingResult result = plan(outAndBack(), 90, person("P", "M"), person("Q", "X"));
        Obstacle obstacle = result.obstacle().orElseThrow();

        assertEquals(Outcome.TOO_SHORT, result.outcome());
        assertEquals(List.of(), result.meetings());
        assertEquals("M", obstacle.closest().orElseThrow().station().id());
        assertEquals(List.of("Q"), obstacle.closest().orElseThrow().endSetBy());
        assertEquals(OptionalInt.of(30 * MINUTE), obstacle.shortfallSeconds());
        assertEquals(List.of(), obstacle.suggestions(), "no other trains run");
    }

    @Test
    void meetingForAMomentIsTooShortAndNeverMeetingIsDifferent() {
        Participant early = new Participant("P", "M", "M", at("08:00:00"), at("10:20:00"), 0);
        MeetingResult touching = plan(outAndBack(), 1, early, person("Q", "X"));
        assertEquals(Outcome.TOO_SHORT, touching.outcome());
        assertEquals(OptionalInt.of(MINUTE), touching.obstacle().orElseThrow().shortfallSeconds());

        Participant tooEarly = new Participant("P", "M", "M", at("08:00:00"), at("09:40:00"), 0);
        MeetingResult apart = plan(outAndBack(), 1, tooEarly, person("Q", "X"));
        assertEquals(Outcome.NO_SHARED_TIME, apart.outcome());
        assertEquals(OptionalInt.empty(), apart.obstacle().orElseThrow().shortfallSeconds());
        assertEquals(-40 * MINUTE, apart.obstacle().orElseThrow().closest().orElseThrow().durationSeconds());
        assertEquals(List.of("P"), apart.obstacle().orElseThrow().closest().orElseThrow().endSetBy());
    }

    @Test
    void namesTheOnlyPersonWhoCannotJoin() {
        Timetable timetable = timetable(
                trip("OUT", "X 10:00:00", "M 10:20:00"), trip("BACK", "M 11:20:00", "X 11:40:00"),
                trip("ELSEWHERE", "FAR 10:00:00", "AWAY 10:20:00"));
        MeetingResult result = plan(timetable, 30, person("P", "M"), person("Q", "X"), person("LOST", "FAR"));

        assertEquals(Outcome.UNREACHABLE, result.outcome());
        assertEquals(List.of("LOST"), result.obstacle().orElseThrow().blockedBy());
        assertEquals(Optional.empty(), result.obstacle().orElseThrow().closest());
    }

    // ---- Suggestions ----

    @Test
    void suggestsTheSmallestChangeForEachTimeAndCalculatesTheMeetingAgain() {
        Timetable timetable = timetable(
                trip("OUT-0", "X 09:48:00", "M 10:08:00"), trip("OUT", "X 10:00:00", "M 10:20:00"),
                trip("BACK", "M 11:20:00", "X 11:40:00"), trip("BACK-2", "M 11:45:00", "X 12:05:00"));
        List<Suggestion> suggestions = plan(timetable, 65, person("P", "M"), person("Q", "X"))
                .obstacle().orElseThrow().suggestions();

        // Five minutes later at home reaches a train 25 minutes later. Being free 15 minutes earlier gains 12.
        assertEquals(List.of(
                new Suggestion("Q", Constraint.HOME_LATER, at("12:00:00"), at("12:05:00"),
                        new Station("M", "M"), at("10:20:00"), at("11:45:00")),
                new Suggestion("Q", Constraint.AVAILABLE_EARLIER, at("10:00:00"), at("09:45:00"),
                        new Station("M", "M"), at("10:08:00"), at("11:20:00"))), suggestions);
    }

    @Test
    void changesOfMoreThanHalfAnHourAreNotSuggested() {
        Timetable justPossible = timetable(trip("OUT", "X 09:30:00", "M 09:50:00"), trip("BACK", "M 11:20:00", "X 11:40:00"));
        Timetable tooEarly = timetable(trip("OUT", "X 09:29:59", "M 09:50:00"), trip("BACK", "M 11:20:00", "X 11:40:00"));

        assertEquals(1, plan(justPossible, 60, person("P", "M"), person("Q", "X")).obstacle().orElseThrow().suggestions().size());
        assertEquals(0, plan(tooEarly, 60, person("P", "M"), person("Q", "X")).obstacle().orElseThrow().suggestions().size());
    }

    @Test
    void suggestedWindowsStayOnTheDateAndWithinADay() {
        Participant fromMidnight = new Participant("P", "M", "M", at("00:10:00"), at("01:00:00"), 0);
        Participant other = new Participant("Q", "M", "M", at("00:20:00"), at("00:40:00"), 0);
        for (Suggestion suggestion : plan(outAndBack(), 40, fromMidnight, other).obstacle().orElseThrow().suggestions()) {
            assertTrue(suggestion.suggestedTime() >= 0);
        }

        Participant wholeDay = new Participant("P", "M", "M", at("00:10:00"), at("24:10:00"), 0);
        Participant short20 = new Participant("Q", "M", "M", at("23:50:00"), at("24:20:00"), 0);
        // Only P leaving later would help, and that would make P's window longer than a day.
        assertEquals(List.of(), plan(outAndBack(), 30, wholeDay, short20).obstacle().orElseThrow().suggestions().stream()
                .filter(suggestion -> suggestion.participant().equals("P")).toList());
    }

    @Test
    void suggestionsDoNotReachDatesWithoutATimetable() {
        // The timetable covers one day. Q could stay later or come earlier, but later is past midnight.
        Participant p = new Participant("P", "M", "M", at("22:30:00"), at("24:30:00"), 0);
        Participant q = new Participant("Q", "M", "M", at("23:00:00"), at("24:00:00"), 0);
        List<Suggestion> suggestions = plan(outAndBack(), 75, p, q).obstacle().orElseThrow().suggestions();

        assertEquals(List.of(new Suggestion("Q", Constraint.AVAILABLE_EARLIER, at("23:00:00"), at("22:45:00"),
                new Station("M", "M"), at("22:45:00"), at("24:00:00"))), suggestions);
    }

    @Test
    void anIncompleteTimetableIsNotPresentedAsAFinalAnswer() {
        Participant p = new Participant("P", "M", "M", at("20:00:00"), at("30:00:00"), 0);
        Participant q = new Participant("Q", "X", "X", at("20:00:00"), at("30:00:00"), 0);
        MeetingResult result = plan(outAndBack(), 30, p, q);

        assertEquals(Outcome.UNREACHABLE, result.outcome());
        assertFalse(result.complete());
    }

    // ---- Missed connections ----

    /** Home from M needs a change at C. The next train from there is direct, and the last goes by D. */
    private final Timetable homeward = timetable(
            trip("OUT", "X 10:00:00", "M 10:20:00"),
            trip("BACK-1", "M 11:00:00", "C 11:10:00"),
            trip("BACK-2", "C 11:15:00", "X 11:25:00"),
            trip("LATER", "C 11:30:00", "X 11:45:00"));

    @Test
    void findsTheNextWayHomeAfterAMissedConnection() {
        Itinerary itinerary = traveller(plan(homeward, 30, person("P", "M"), changes("Q", 1)));
        // The homeward journey already prefers the earlier arrival, so the later train is the fallback.
        assertEquals(1, itinerary.missedConnections().size());
        MissedConnection missed = itinerary.missedConnections().getFirst();

        assertEquals("C", missed.stationId());
        assertEquals("BACK-2", missed.missed().tripId());
        assertEquals(at("11:45:00"), missed.fallback().orElseThrow().arrival());
        assertEquals("LATER", missed.fallback().orElseThrow().rides().getFirst().tripId());
    }

    @Test
    void saysWhenTheDeadlineWouldBeMissed() {
        Participant tight = new Participant("Q", "X", "X", at("10:00:00"), at("11:44:59"), 1);

        assertEquals(Optional.empty(), traveller(plan(homeward, 30, person("P", "M"), tight))
                .missedConnections().getFirst().fallback());
    }

    @Test
    void aFallbackCanUseOnlyTheChangesThatAreLeft() {
        Timetable viaD = timetable(
                trip("OUT", "X 10:00:00", "M 10:20:00"), trip("BACK-1", "M 11:00:00", "C 11:10:00"),
                trip("BACK-2", "C 11:15:00", "X 11:25:00"),
                trip("DETOUR-1", "C 11:20:00", "D 11:30:00"), trip("DETOUR-2", "D 11:35:00", "X 11:45:00"));

        assertEquals(Optional.empty(), traveller(plan(viaD, 30, person("P", "M"), changes("Q", 1)))
                .missedConnections().getFirst().fallback());
        assertEquals(at("11:45:00"), traveller(plan(viaD, 30, person("P", "M"), changes("Q", 2)))
                .missedConnections().getFirst().fallback().orElseThrow().arrival());
    }

    @Test
    void aFallbackObeysPlatformsAndCannotLeaveBeforeTheMissedTrain() {
        Map<String, Map<String, Integer>> walks = Map.of("C/1", Map.of("C/1", 0, "C/2", 600));
        Timetable timetable = timetable(walks,
                trip("OUT", "X/1 10:00:00", "M/1 10:20:00"), trip("BACK-1", "M/1 11:00:00", "C/1 11:05:00"),
                trip("GONE", "C/1 11:06:00", "X/1 11:30:00"), trip("BACK-2", "C/1 11:12:00", "X/1 11:20:00"),
                trip("BANNED", "C/3 11:13:00", "X/1 11:21:00"), trip("TOO-FAR", "C/2 11:14:00", "X/1 11:22:00"),
                trip("OK", "C/2 11:15:00", "X/1 11:40:00"));
        MissedConnection missed = traveller(plan(timetable, 30, person("P", "M"), changes("Q", 1)))
                .missedConnections().getFirst();

        // GONE has already left, although it would arrive before OK. The walk to platform 2 takes ten minutes, and platform 3 is not allowed.
        assertEquals("BACK-2", missed.missed().tripId());
        assertEquals("OK", missed.fallback().orElseThrow().rides().getFirst().tripId());
    }

    @Test
    void theMissedTrainCannotBeBoardedEvenAmongOthersAtTheSameTime() {
        Timetable timetable = timetable(
                trip("OUT", "X 10:00:00", "M 10:20:00"), trip("BACK-1", "M 11:00:00", "C 11:10:00"),
                trip("B-FAST", "C 11:15:00", "X 11:25:00"),
                trip("A-SLOW", "C 11:15:00", "X 11:50:00"), trip("C-SLOW", "C 11:15:00", "X 11:40:00"));
        MissedConnection missed = traveller(plan(timetable, 30, person("P", "M"), changes("Q", 1)))
                .missedConnections().getFirst();

        assertEquals("B-FAST", missed.missed().tripId());
        assertEquals("C-SLOW", missed.fallback().orElseThrow().rides().getFirst().tripId());
    }

    @Test
    void everyConnectionIsMissedSeparatelyIncludingAfterMidnight() {
        Service daily = new Service("D", EnumSet.allOf(DayOfWeek.class),
                LocalDate.of(2027, 1, 1), LocalDate.of(2027, 12, 31), Set.of(), Set.of());
        Timetable night = timetable(List.of(daily),
                tripOn("D", "OUT", "X 21:00:00", "M 21:20:00"), tripOn("D", "N1", "M 23:40:00", "C 23:55:00"),
                tripOn("D", "N2", "C 24:05:00", "D 24:15:00"), tripOn("D", "N3", "D 24:20:00", "X 24:30:00"),
                tripOn("D", "EARLY-1", "C 05:00:00", "E 05:10:00"), tripOn("D", "EARLY-2", "E 05:15:00", "X 05:30:00"));
        Participant host = new Participant("P", "M", "M", at("21:00:00"), at("30:00:00"), 0);
        Participant guest = new Participant("Q", "X", "X", at("21:00:00"), at("29:45:00"), 2);
        List<MissedConnection> missed = traveller(plan(night, 60, host, guest)).missedConnections();

        assertEquals(List.of("N2", "N3"), missed.stream().map(each -> each.missed().tripId()).toList());
        Ride fallback = missed.getFirst().fallback().orElseThrow().rides().getFirst();
        assertEquals("EARLY-1", fallback.tripId());
        assertEquals(DATE.plusDays(1), fallback.serviceDate());
        assertEquals(Optional.empty(), missed.getLast().fallback(), "nothing else leaves D");
    }

    // ---- Comparison with trying everything ----

    @Test
    void agreesWithTryingEverythingOnRandomNetworks() {
        Map<Outcome, Integer> outcomes = new HashMap<>();
        int suggestions = 0;
        int fallbacks = 0;
        int failures = 0;
        for (int seed = 0; seed < 600; seed++) {
            Request request = randomRequest(seed);
            MeetingResult result = compare(seed, request);
            outcomes.merge(result.outcome(), 1, Integer::sum);
            suggestions += result.obstacle().map(obstacle -> obstacle.suggestions().size()).orElse(0);
            for (Meeting meeting : result.meetings()) {
                for (Itinerary itinerary : meeting.itineraries()) {
                    for (MissedConnection missed : itinerary.missedConnections()) {
                        fallbacks += missed.fallback().isPresent() ? 1 : 0;
                        failures += missed.fallback().isPresent() ? 0 : 1;
                    }
                }
            }
        }
        // Guards against networks that never reach part of the planner.
        String counts = outcomes + ", suggestions " + suggestions + ", fallbacks " + fallbacks + ", none " + failures;
        System.out.println("Random groups: " + counts);
        for (Outcome outcome : List.of(Outcome.FOUND, Outcome.UNREACHABLE, Outcome.NO_SHARED_TIME, Outcome.TOO_SHORT)) {
            assertTrue(outcomes.getOrDefault(outcome, 0) >= 15, counts);
        }
        assertTrue(suggestions >= 50 && fallbacks >= 20 && failures >= 20, counts);
    }

    /**
     * The same comparison around midnight, where trains of three service days meet, for every size of
     * group. Some trains run daily and others only on the day before, the day itself or the day after.
     */
    @Test
    void agreesWithTryingEverythingAroundMidnight() {
        Map<Outcome, Integer> outcomes = new HashMap<>();
        Map<Integer, Integer> meetingsBySize = new HashMap<>();
        Set<LocalDate> serviceDates = new HashSet<>();
        int afterMidnight = 0;
        for (int seed = 0; seed < 700; seed++) {
            Request request = aroundMidnight(seed, 2 + seed % 7);
            MeetingResult result = compare(seed, request);
            outcomes.merge(result.outcome(), 1, Integer::sum);
            for (Meeting meeting : result.meetings()) {
                meetingsBySize.merge(request.people().size(), 1, Integer::sum);
                afterMidnight += meeting.end() > Timetable.SECONDS_PER_DAY ? 1 : 0;
                meeting.itineraries().forEach(each -> each.homeward().rides().forEach(ride -> serviceDates.add(ride.serviceDate())));
            }
        }
        String counts = outcomes + ", meetings by size " + meetingsBySize + ", after midnight " + afterMidnight;
        System.out.println("Around midnight: " + counts);
        assertEquals(Set.of(DATE.minusDays(1), DATE, DATE.plusDays(1)), serviceDates);
        for (int size = 2; size <= 8; size++) {
            assertTrue(meetingsBySize.getOrDefault(size, 0) >= 10, counts);
        }
        assertTrue(afterMidnight >= 30 && outcomes.getOrDefault(Outcome.TOO_SHORT, 0) >= 30, counts);
    }

    /** Moves a random request to the night before or after the travel date, and gives every train a service. */
    private static Request aroundMidnight(int seed, int size) {
        Request request = randomRequest(seed);
        Random random = new Random(seed);
        Set<DayOfWeek> everyDay = EnumSet.allOf(DayOfWeek.class);
        LocalDate first = DATE.minusDays(3);
        LocalDate last = DATE.plusDays(3);
        List<Service> services = List.of(new Service("DAILY", everyDay, first, last, Set.of(), Set.of()),
                new Service("BEFORE", Set.of(DATE.minusDays(1).getDayOfWeek()), first, last, Set.of(), Set.of()),
                new Service("AFTER", Set.of(DATE.plusDays(1).getDayOfWeek()), first, last, Set.of(), Set.of()));
        boolean early = seed % 3 == 0;
        List<Trip> trips = new ArrayList<>();
        for (Trip trip : request.timetable().trips()) {
            // An early group needs trains of the night before, which are written after 24:00 on that day.
            int kind = random.nextInt(4);
            String service = kind < 2 || trips.isEmpty() ? "DAILY" : kind == 2 ? (early ? "BEFORE" : "DAILY") : early ? "DAILY" : "AFTER";
            int hours = service.equals("BEFORE") ? 14 : service.equals("AFTER") ? -10 : early && random.nextBoolean() ? 14 : early ? -10 : 13;
            trips.add(new Trip(trip.id(), trip.route(), service, trip.stopTimes().stream().map(stop -> new StopTime(stop.stationId(),
                    stop.platformId(), stop.arrival() + hours * 3600, stop.departure() + hours * 3600, stop.canBoard(), stop.canAlight())).toList()));
        }
        Timetable timetable = new Timetable(
                request.timetable().stations(), services, trips, request.timetable().transfers(), FeedInfo.NONE);
        int moved = (early ? -10 : 13) * 3600;
        List<Participant> people = new ArrayList<>();
        for (int i = 0; i < size; i++) {
            // Large groups rarely share a station when everyone starts somewhere else.
            Participant person = request.people().get(size > 4 ? i % 2 : i % request.people().size());
            int from = Math.min(person.availableFrom() + moved + 300 * random.nextInt(4), Timetable.SECONDS_PER_DAY - 60);
            people.add(new Participant("P" + i, person.originId(), person.homeId(), from,
                    from + 3600 + 300 * random.nextInt(size > 4 ? 48 : 36), size > 4 ? 3 : person.maxChanges()));
        }
        return new Request(timetable, people, List.of(60, 1800, 3600).get(random.nextInt(3)), request.buffer());
    }

    @Test
    void aStricterRequestNeverGivesALongerMeeting() {
        int shorter = 0;
        for (int seed = 0; seed < 300; seed++) {
            Request request = randomRequest(seed);
            int before = longest(request.timetable(), request.people(), request.buffer());
            for (int i = 0; i < request.people().size(); i++) {
                Participant person = request.people().get(i);
                List<Participant> stricter = new ArrayList<>(List.of(
                        with(person, person.availableFrom() + 900, person.homeBy(), person.maxChanges()),
                        with(person, person.availableFrom(), person.homeBy() - 900, person.maxChanges())));
                if (person.maxChanges() > 0) {
                    stricter.add(with(person, person.availableFrom(), person.homeBy(), person.maxChanges() - 1));
                }
                for (Participant changed : stricter) {
                    List<Participant> people = new ArrayList<>(request.people());
                    people.set(i, changed);
                    int after = longest(request.timetable(), people, request.buffer());
                    assertTrue(after <= before, "seed " + seed + ", " + changed);
                    shorter += after < before ? 1 : 0;
                }
            }
            assertTrue(longest(request.timetable(), request.people(), request.buffer() + 120) <= before, "seed " + seed);
        }
        assertTrue(shorter > 100, "only " + shorter + " changes mattered");
    }

    private static Participant with(Participant person, int from, int until, int maxChanges) {
        return new Participant(person.name(), person.originId(), person.homeId(), from, until, maxChanges);
    }

    /** The longest shared time, which is negative when people miss each other, or the lowest number without a station. */
    private static int longest(Timetable timetable, List<Participant> people, int buffer) {
        MeetingResult result = new MeetingPlanner(snapshot(timetable)).findMeetings(DATE, people, 1, buffer);
        return result.meetings().stream().findFirst().or(() -> result.obstacle().orElseThrow().closest())
                .map(Meeting::durationSeconds).orElse(Integer.MIN_VALUE);
    }

    private static MeetingResult compare(int seed, Request request) {
        String context = "seed " + seed;
        Timetable timetable = request.timetable();
        List<Participant> people = request.people();
        ExhaustivePlanner reference = new ExhaustivePlanner(timetable, DATE, request.buffer());
        MeetingResult result = new MeetingPlanner(snapshot(timetable))
                .findMeetings(DATE, people, request.minimum(), request.buffer());
        List<ExhaustivePlanner.Option> options = reference.options(people);
        List<ExhaustivePlanner.Option> enough =
                options.stream().filter(option -> option.duration() >= request.minimum()).limit(3).toList();

        assertEquals(enough, result.meetings().stream().map(GroupOptimiserTest::option).toList(), context);
        for (Meeting meeting : result.meetings()) {
            checkMeeting(context, request, reference, meeting);
        }
        assertEquals(enough.isEmpty(), result.obstacle().isPresent(), context);
        if (enough.isEmpty()) {
            Obstacle obstacle = result.obstacle().orElseThrow();
            assertEquals(options.stream().findFirst(), obstacle.closest().map(GroupOptimiserTest::option), context);
            Outcome expected = options.isEmpty() ? Outcome.UNREACHABLE
                    : options.getFirst().duration() < 0 ? Outcome.NO_SHARED_TIME : Outcome.TOO_SHORT;
            assertEquals(expected, result.outcome(), context);
            assertEquals(expected == Outcome.TOO_SHORT
                    ? OptionalInt.of(request.minimum() - options.getFirst().duration()) : OptionalInt.empty(),
                    obstacle.shortfallSeconds(), context);
            assertEquals(options.isEmpty() ? reference.blockedBy(people) : List.of(), obstacle.blockedBy(), context);
            assertEquals(reference.changes(people, request.minimum()), obstacle.suggestions().stream()
                    .map(each -> new ExhaustivePlanner.Change(each.participant(), each.constraint(), each.originalTime(),
                            each.suggestedTime(), each.station().id(), each.start(), each.end())).toList(), context);
        }
        return result;
    }

    private static void checkMeeting(String context, Request request, ExhaustivePlanner reference, Meeting meeting) {
        JourneyChecker checker = new JourneyChecker(request.timetable(), DATE, request.buffer());
        for (Itinerary itinerary : meeting.itineraries()) {
            Participant person = itinerary.participant();
            checker.check(itinerary.outbound(), person.availableFrom(), person.homeBy(), person.maxChanges());
            checker.check(itinerary.homeward(), person.availableFrom(), person.homeBy(), person.maxChanges());
            assertEquals(itinerary.homeward().changes().size(), itinerary.missedConnections().size(), context);
            for (int i = 0; i < itinerary.missedConnections().size(); i++) {
                MissedConnection missed = itinerary.missedConnections().get(i);
                assertEquals(itinerary.homeward().rides().get(i + 1), missed.missed(), context);
                int changesLeft = person.maxChanges() - i - 1;
                Best expected = reference.router().afterMissing(itinerary.homeward().rides().get(i).alighting(),
                        missed.missed(), person.homeId(), person.homeBy(), person.maxChanges() - i);
                assertEquals(Optional.ofNullable(expected), missed.fallback()
                        .map(journey -> new Best(journey.arrival(), journey.rides().size(), journey.arrival())), context);
                missed.fallback().ifPresent(journey -> checker.check(journey,
                        missed.missed().boarding().departure(), person.homeBy(), changesLeft));
            }
        }
    }

    private static ExhaustivePlanner.Option option(Meeting meeting) {
        return new ExhaustivePlanner.Option(meeting.station().id(), meeting.start(), meeting.end(),
                meeting.longestReservedSeconds(), meeting.totalChanges());
    }

    private record Request(Timetable timetable, List<Participant> people, int minimum, int buffer) {
    }

    private static Request randomRequest(int seed) {
        Random random = new Random(seed);
        int stations = 3 + random.nextInt(3);
        Trip[] trips = seed % 2 == 0 ? scatteredTrips(random, stations) : branchTrips(random, stations);
        Map<String, Map<String, Integer>> walks = new HashMap<>();
        for (int s = 0; s < stations; s++) {
            for (int from = 1; from <= 2; from++) {
                for (int to = 1; to <= 2; to++) {
                    if (random.nextInt(6) > 0) {
                        walks.computeIfAbsent("S" + s + "/" + from, id -> new HashMap<>())
                                .put("S" + s + "/" + to, List.of(0, 180, 240, 300).get(random.nextInt(4)));
                    }
                }
            }
        }
        Timetable timetable = timetable(walks, trips);
        List<String> ids = timetable.stations().stream().map(Station::id).toList();
        List<Participant> people = new ArrayList<>();
        int size = random.nextInt(10) == 0 ? 8 : 2 + random.nextInt(2);
        // Large groups rarely share a station when everyone starts somewhere else.
        List<String> places = size == 8 ? ids.subList(0, 2) : ids;
        for (int i = 0; i < size; i++) {
            int from = at("10:00:00") + 300 * random.nextInt(12);
            String origin = places.get(random.nextInt(places.size()));
            String home = random.nextInt(3) == 0 ? places.get(random.nextInt(places.size())) : origin;
            people.add(new Participant("P" + i, origin, home, from, from + 1800 + 300 * random.nextInt(40), random.nextInt(4)));
        }
        return new Request(timetable, people, List.of(60, 1800, 3600, 5400).get(random.nextInt(4)), 60 * random.nextInt(3));
    }

    /** Trains between any stations at any time. */
    private static Trip[] scatteredTrips(Random random, int stations) {
        Trip[] trips = new Trip[10 + random.nextInt(13)];
        for (int i = 0; i < trips.length; i++) {
            int time = at("10:00:00") + 300 * random.nextInt(30);
            String[] stops = new String[2 + random.nextInt(2)];
            for (int j = 0; j < stops.length; j++) {
                stops[j] = "S" + random.nextInt(stations) + "/" + (1 + random.nextInt(2)) + " " + ServiceTime.format(time)
                        + (random.nextInt(15) == 0 ? " no-board" : "") + (random.nextInt(15) == 0 ? " no-alight" : "");
                time += 300 * random.nextInt(5);
            }
            trips[i] = trip("T" + i, stops);
        }
        return trips;
    }

    /** Regular trains between a hub and every other station, so that most journeys change at the hub. */
    private static Trip[] branchTrips(Random random, int stations) {
        List<Trip> trips = new ArrayList<>();
        for (int branch = 1; branch < stations; branch++) {
            for (boolean outwards : List.of(true, false)) {
                // Frequent trains away from the hub leave something to catch after a missed connection.
                int interval = (outwards ? List.of(600, 900, 1200) : List.of(1800, 2400, 3000)).get(random.nextInt(3));
                int ride = 300 + 60 * random.nextInt(10);
                String hub = "S0/" + (1 + random.nextInt(2)) + " ";
                String end = "S" + branch + "/1 ";
                for (int time = at("10:00:00") + 60 * random.nextInt(15); time < at("12:45:00"); time += interval) {
                    trips.add(trip("B" + trips.size(), (outwards ? hub : end) + ServiceTime.format(time),
                            (outwards ? end : hub) + ServiceTime.format(time + ride)));
                }
            }
        }
        return trips.toArray(Trip[]::new);
    }

    // ---- Helpers ----

    /** One train to M at 10:00 and one back at 11:20. */
    private static Timetable outAndBack() {
        return timetable(trip("OUT", "X 10:00:00", "M 10:20:00"), trip("BACK", "M 11:20:00", "X 11:40:00"));
    }

    private static MeetingResult plan(Timetable timetable, int minutes, Participant... people) {
        return new MeetingPlanner(snapshot(timetable)).findMeetings(DATE, List.of(people), minutes * MINUTE, 0);
    }

    /** Free from 10:00 until 12:00. */
    private static Participant person(String name, String station) {
        return new Participant(name, station, station, at("10:00:00"), at("12:00:00"), 3);
    }

    private static Participant changes(String name, int maxChanges) {
        return new Participant(name, "X", "X", at("10:00:00"), at("12:00:00"), maxChanges);
    }

    private static Participant[] everyoneAtX(int size) {
        return IntStream.range(0, size).mapToObj(i -> person("P" + i, "X")).toArray(Participant[]::new);
    }

    /** The second person's itinerary at M. */
    private static Itinerary traveller(MeetingResult result) {
        return result.meetings().stream().filter(meeting -> meeting.station().id().equals("M")).findFirst()
                .orElseThrow().itineraries().getLast();
    }

    private static List<String> ids(List<Meeting> meetings) {
        return meetings.stream().map(meeting -> meeting.station().id()).toList();
    }

    private static int at(String time) {
        return ServiceTime.parse(time);
    }
}
