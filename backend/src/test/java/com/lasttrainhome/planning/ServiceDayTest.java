package com.lasttrainhome.planning;

import static com.lasttrainhome.TestTimetables.describe;
import static com.lasttrainhome.TestTimetables.snapshot;
import static com.lasttrainhome.TestTimetables.timetable;
import static com.lasttrainhome.TestTimetables.tripOn;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lasttrainhome.planning.MeetingResult.Outcome;
import com.lasttrainhome.routing.GraphRouter;
import com.lasttrainhome.routing.Journey;
import com.lasttrainhome.routing.JourneySearch;
import com.lasttrainhome.routing.Ride;
import com.lasttrainhome.transit.FeedInfo;
import com.lasttrainhome.transit.Service;
import com.lasttrainhome.transit.ServiceTime;
import com.lasttrainhome.transit.Station;
import com.lasttrainhome.transit.Timetable;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/** Checks which trains a travel date can use, and what the planner says when there are none. */
class ServiceDayTest {

    private static final LocalDate FRIDAY = LocalDate.of(2027, 1, 15);
    private static final LocalDate SATURDAY = FRIDAY.plusDays(1);
    private static final LocalDate SUNDAY = FRIDAY.plusDays(2);

    private static final Service FRIDAYS = service("FRI", EnumSet.of(DayOfWeek.FRIDAY), Set.of(), Set.of());
    private static final Service DAILY = service("ALL", EnumSet.allOf(DayOfWeek.class), Set.of(), Set.of());

    /** Runs on Fridays only, leaving Y at 01:10 on Saturday morning. */
    private final Timetable fridayNight = timetable(List.of(FRIDAYS),
            tripOn("FRI", "NIGHT", "X 23:50:00", "Y 25:05:00 25:10:00", "Z 25:30:00"));

    @Test
    void aLateTrainIsUsedOnTheEveningItStarts() {
        Journey journey = arrivals(fridayNight, FRIDAY, "X", at("23:00:00")).get("Z");

        assertEquals(describe("NIGHT", FRIDAY, "X", at("23:50:00"), "Z", at("25:30:00")), describe(journey.rides().getFirst()));
    }

    @Test
    void theSameTrainIsFoundAfterMidnightOnTheNextDate() {
        Journey journey = arrivals(fridayNight, SATURDAY, "Y", at("01:00:00")).get("Z");

        assertEquals(describe("NIGHT", FRIDAY, "Y", at("01:10:00"), "Z", at("01:30:00")), describe(journey.rides().getFirst()));
    }

    @Test
    void aLateTrainDoesNotAlsoRunEarlyOnItsOwnServiceDate() {
        assertEquals(Set.of("Y"), arrivals(fridayNight, SUNDAY, "Y", 0).keySet());
        assertEquals(at("25:30:00"),
                arrivals(fridayNight, FRIDAY, "Y", at("01:00:00")).get("Z").arrival());
    }

    @Test
    void boardingAfterMidnightKeepsItsExactBoundary() {
                assertTrue(arrivals(fridayNight, SATURDAY, "Y", at("01:10:00")).containsKey("Z"));
        assertFalse(arrivals(fridayNight, SATURDAY, "Y", at("01:10:00") + 1).containsKey("Z"));
    }

    @Test
    void aStopLeftBeforeMidnightCannotBeUsedOnTheNextDate() {
        assertEquals(Set.of("Y", "Z"),
                departures(fridayNight, SATURDAY, "Z", at("02:00:00")).keySet());
    }

    @Test
    void aTrainLeavingAtExactlyMidnightBelongsToBothTimelines() {
        Timetable timetable = timetable(List.of(FRIDAYS), tripOn("FRI", "T", "X 24:00:00", "Y 24:20:00"));

        assertEquals(at("24:00:00"),
                departures(timetable, FRIDAY, "Y", at("25:00:00")).get("X").departure());
        assertEquals(0, departures(timetable, SATURDAY, "Y", at("01:00:00")).get("X").departure());
    }

    @Test
    void aTrainWaitingAcrossMidnightCanStillBeBoarded() {
        Timetable timetable = timetable(List.of(FRIDAYS),
                tripOn("FRI", "T", "W 23:30:00", "X 23:58:00 24:02:00", "Y 24:20:00"));

        assertEquals(at("00:20:00"), arrivals(timetable, SATURDAY, "X", 0).get("Y").arrival());
    }

    @Test
    void aTrainCanLastMoreThanOneMidnight() {
        Timetable timetable = timetable(List.of(FRIDAYS), tripOn("FRI", "T", "X 23:00:00", "Y 49:00:00", "Z 50:00:00"));

        Ride ride = arrivals(timetable, SUNDAY, "Y", 0).get("Z").rides().getFirst();
        assertEquals(describe("T", FRIDAY, "Y", at("01:00:00"), "Z", at("02:00:00")), describe(ride));
    }

    @Test
    void aRemovedDateCancelsItsLateTrainsButNotThoseOfTheDayBefore() {
        Service noSaturday = service("ALL", EnumSet.allOf(DayOfWeek.class), Set.of(), Set.of(SATURDAY));
        Timetable timetable = timetable(List.of(noSaturday), tripOn("ALL", "T", "X 25:10:00", "Y 25:30:00"));

        assertTrue(arrivals(timetable, SATURDAY, "X", 0).containsKey("Y"), "Friday's train");
        assertFalse(arrivals(timetable, SUNDAY, "X", 0).get("Y").arrival() < at("24:00:00"),
                "Saturday's train");
    }

    @Test
    void anAddedDateBringsItsLateTrainsToTheNextMorning() {
        Service onlyAdded = service("FRI", Set.of(), Set.of(FRIDAY), Set.of());
        Timetable timetable = timetable(List.of(onlyAdded), tripOn("FRI", "T", "X 25:10:00", "Y 25:30:00"));

        assertEquals(FRIDAY,
                arrivals(timetable, SATURDAY, "X", 0).get("Y").rides().getFirst().serviceDate());
    }

    @Test
    void anEveningCanEndWithTheNextDaysFirstTrain() {
        Timetable timetable = timetable(List.of(DAILY), tripOn("ALL", "EARLY", "X 05:30:00", "Y 05:50:00"));

        Ride ride = departures(timetable, FRIDAY, "Y", at("30:00:00")).get("X").rides().getFirst();
        assertEquals(describe("EARLY", SATURDAY, "X", at("29:30:00"), "Y", at("29:50:00")), describe(ride));
    }

    @Test
    void missingADailyTrainLeadsToTheOneOnTheNextDay() {
        Timetable timetable = timetable(List.of(DAILY), tripOn("ALL", "T", "X 10:00:00", "Y 10:10:00"));

        Ride ride = arrivals(timetable, FRIDAY, "X", at("10:00:01")).get("Y").rides().getFirst();
        assertEquals(describe("T", SATURDAY, "X", at("34:00:00"), "Y", at("34:10:00")), describe(ride));
    }

    @Test
    void theServiceDateDecidesBetweenWeekdayAndWeekendTrains() {
        Service weekend = service("WEEKEND", EnumSet.of(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY), Set.of(), Set.of());
        Timetable timetable = timetable(List.of(FRIDAYS, weekend),
                tripOn("FRI", "FAST", "X 10:00:00", "Y 10:10:00"),
                tripOn("WEEKEND", "SLOW", "X 10:00:00", "Y 10:40:00"));

        assertEquals(at("10:10:00"), arrivals(timetable, FRIDAY, "X", 0).get("Y").arrival());
        assertEquals(at("10:40:00"), arrivals(timetable, SATURDAY, "X", 0).get("Y").arrival());
    }

    @Test
    void plansAMeetingThatEndsAfterMidnight() {
        Timetable timetable = timetable(List.of(DAILY),
                tripOn("ALL", "OUT", "X 21:00:00", "M 21:30:00"),
                tripOn("ALL", "BACK", "M 25:10:00", "X 25:40:00"));
        Participant host = new Participant("P", "M", "M", at("20:00:00"), at("26:00:00"), 0);
        Participant guest = new Participant("Q", "X", "X", at("20:30:00"), at("25:40:00"), 0);

        MeetingResult result = new MeetingPlanner(snapshot(timetable)).findMeetings(FRIDAY, List.of(host, guest), 60, 0);

        Meeting best = result.meetings().getFirst();
        assertEquals("M", best.station().id());
        assertEquals(at("21:30:00"), best.start());
        assertEquals(at("25:10:00"), best.end());
    }

    @Test
    void saysWhyThereIsNoMeeting() {
        Timetable timetable = timetable(List.of(FRIDAYS),
                tripOn("FRI", "OUT", "X 10:00:00", "M 10:20:00"), tripOn("FRI", "BACK", "M 11:20:00", "X 11:40:00"));

        assertEquals(Outcome.FOUND, outcome(timetable, FRIDAY, 60));
        assertEquals(Outcome.TOO_SHORT, outcome(timetable, FRIDAY, 7200));
        assertEquals(Outcome.NO_SERVICE, outcome(timetable, SATURDAY, 60));
        assertEquals(Outcome.DATE_NOT_COVERED, outcome(timetable, LocalDate.of(2026, 12, 31), 60));
        assertEquals(Outcome.DATE_NOT_COVERED, outcome(timetable, LocalDate.of(2028, 1, 1), 60));
    }

    /** Three trains from Friday run early on Saturday, and no train of Saturday's own. */
    private final Timetable fridayNightOnly = timetable(List.of(FRIDAYS),
            tripOn("FRI", "N1", "X 24:20:00", "M 24:40:00"), tripOn("FRI", "N2", "M 25:00:00", "X 25:20:00"),
            tripOn("FRI", "N3", "Y 24:30:00", "Z 24:50:00"));

    @Test
    void trainsOfTheNightBeforeAreAServiceOnTheirSecondDay() {
        MeetingResult apart = plan(fridayNightOnly, SATURDAY, 10,
                stays("P", "X", "00:10:00", "02:00:00"), stays("Q", "Y", "00:10:00", "02:00:00"));
        assertEquals(Outcome.UNREACHABLE, apart.outcome());
        assertTrue(apart.complete());

        assertEquals(Outcome.FOUND, plan(fridayNightOnly, SATURDAY, 20,
                stays("P", "M", "00:10:00", "02:00:00"), stays("Q", "X", "00:10:00", "02:00:00")).outcome());
        assertEquals(Outcome.TOO_SHORT, plan(fridayNightOnly, SATURDAY, 60,
                stays("P", "M", "00:10:00", "01:10:00"), stays("Q", "X", "00:10:00", "01:20:00")).outcome());
        // Q can stay at X until 00:30, but P is available only from 01:10.
        assertEquals(Outcome.NO_SHARED_TIME, plan(fridayNightOnly, SATURDAY, 10,
                stays("P", "X", "01:10:00", "02:00:00"), stays("Q", "X", "00:10:00", "00:50:00")).outcome());
    }

    @Test
    void thereIsNoServiceWhenTheNightTrainsHaveGone() {
        Participant p = stays("P", "X", "18:00:00", "23:00:00");
        Participant q = stays("Q", "Y", "18:00:00", "23:00:00");
        assertEquals(Outcome.NO_SERVICE, plan(fridayNightOnly, SATURDAY, 10, p, q).outcome());
        // A ride has to fit between leaving and the deadline. N3 is the last one, from 00:30 to 00:50.
        assertEquals(Outcome.NO_SERVICE, plan(fridayNightOnly, SATURDAY, 10,
                stays("P", "X", "00:20:01", "00:49:59"), stays("Q", "Y", "00:30:01", "00:59:00")).outcome());
        assertEquals(Outcome.UNREACHABLE, plan(fridayNightOnly, SATURDAY, 10,
                stays("P", "X", "00:20:01", "00:49:59"), stays("Q", "Y", "00:30:00", "00:50:00")).outcome());
        // A day with trains keeps its answer, even when none of them suits these people.
        assertEquals(Outcome.UNREACHABLE, plan(fridayNightOnly, FRIDAY, 10, p, q).outcome());
    }

    @Test
    void trainsOfTheNextDayCountWhenTheEveningReachesThem() {
        Timetable saturdays = timetable(List.of(DAILY, service("SAT", EnumSet.of(DayOfWeek.SATURDAY), Set.of(), Set.of())),
                tripOn("SAT", "EARLY", "X 00:30:00", "M 00:50:00"), tripOn("SAT", "LATE", "Y 10:00:00", "Z 10:10:00"));

        assertEquals(Outcome.NO_SERVICE, plan(saturdays, FRIDAY, 10,
                stays("P", "X", "20:00:00", "24:40:00"), stays("Q", "Y", "20:00:00", "24:40:00")).outcome());
        assertEquals(Outcome.UNREACHABLE, plan(saturdays, FRIDAY, 10,
                stays("P", "X", "20:00:00", "24:50:00"), stays("Q", "Y", "20:00:00", "24:40:00")).outcome());
    }

    @Test
    void datesPublishedByTheFeedDecideTheOutcome() {
        Timetable calendarOnly = timetable(List.of(DAILY),
                tripOn("ALL", "OUT", "X 10:00:00", "M 10:20:00"), tripOn("ALL", "BACK", "M 11:20:00", "X 11:40:00"));
        FeedInfo published = new FeedInfo(Optional.empty(),
                Optional.of(LocalDate.of(2027, 3, 1)), Optional.of(LocalDate.of(2028, 1, 31)));
        Timetable timetable = new Timetable(calendarOnly.stations(), calendarOnly.services(), calendarOnly.trips(),
                calendarOnly.transfers(), published);

        assertEquals(Outcome.FOUND, outcome(calendarOnly, FRIDAY, 60));
        assertEquals(Outcome.DATE_NOT_COVERED, outcome(timetable, FRIDAY, 60), "in the calendar but not reliable");
        assertEquals(Outcome.FOUND, outcome(timetable, LocalDate.of(2027, 3, 1), 60));
        assertEquals(Outcome.NO_SERVICE, outcome(timetable, LocalDate.of(2028, 1, 15), 60), "covered, with no trains");
        assertEquals(Outcome.DATE_NOT_COVERED, outcome(timetable, LocalDate.of(2028, 2, 1), 60));
    }

    @Test
    void aPastTimetableCanStillBeSimulatedOnItsOwnDates() {
        Service in2020 = new Service("OLD", EnumSet.allOf(DayOfWeek.class),
                LocalDate.of(2020, 1, 1), LocalDate.of(2020, 12, 31), Set.of(), Set.of());
        Timetable timetable = timetable(List.of(in2020),
                tripOn("OLD", "OUT", "X 10:00:00", "M 10:20:00"), tripOn("OLD", "BACK", "M 11:20:00", "X 11:40:00"));

        assertEquals(Outcome.FOUND, outcome(timetable, LocalDate.of(2020, 6, 1), 60));
        assertEquals(Outcome.DATE_NOT_COVERED, outcome(timetable, FRIDAY, 60));
    }

    @Test
    void saysWhenTheNextMorningIsNotCovered() {
        Timetable timetable = timetable(List.of(DAILY),
                tripOn("ALL", "OUT", "X 21:00:00", "M 21:30:00"), tripOn("ALL", "FIRST", "M 05:00:00", "X 05:30:00"));
        LocalDate lastDate = LocalDate.of(2027, 12, 31);
        List<Participant> untilMorning = List.of(new Participant("P", "M", "M", at("20:00:00"), at("30:00:00"), 0),
                new Participant("Q", "X", "X", at("20:00:00"), at("30:00:00"), 0));
        List<Participant> untilMidnight = List.of(new Participant("P", "M", "M", at("20:00:00"), at("24:00:00"), 0),
                new Participant("Q", "X", "X", at("20:00:00"), at("24:00:00"), 0));
        MeetingPlanner planner = new MeetingPlanner(snapshot(timetable));

        MeetingResult dayBefore = planner.findMeetings(lastDate.minusDays(1), untilMorning, 60, 0);
        assertEquals(Outcome.FOUND, dayBefore.outcome());
        assertTrue(dayBefore.complete());

        MeetingResult last = planner.findMeetings(lastDate, untilMorning, 60, 0);
        assertEquals(Outcome.UNREACHABLE, last.outcome());
        assertFalse(last.complete());
        assertTrue(planner.findMeetings(lastDate, untilMidnight, 60, 0).complete());
    }

    @Test
    void saysWhenThePreviousNightIsNotCovered() {
        Timetable timetable = timetable(List.of(DAILY), tripOn("ALL", "NIGHT", "M 24:40:00", "X 25:00:00"));
        LocalDate firstDate = LocalDate.of(2027, 1, 1);

        assertFalse(timetable.coversWindow(firstDate, at("00:59:59"), at("02:00:00")));
        assertTrue(timetable.coversWindow(firstDate, at("01:00:00"), at("02:00:00")), "the last night train has arrived");
        assertTrue(timetable.coversWindow(firstDate.plusDays(1), at("00:10:00"), at("02:00:00")));
    }

    @Test
    void anUncoveredPreviousDateDoesNotMatterWithoutNightTrains() {
        Timetable timetable = timetable(List.of(DAILY), tripOn("ALL", "T", "X 10:00:00", "M 10:20:00"));

        assertTrue(timetable.coversWindow(LocalDate.of(2027, 1, 1), 0, at("12:00:00")));
    }

    /** Direct journeys from a station, by the earliest arrival. */
    private static Map<String, Journey> arrivals(Timetable timetable, LocalDate date, String originId, int from) {
        return journeys(timetable, new GraphRouter(timetable, date, 0).earliestArrivals(originId, from, at("48:00:00"), 0));
    }

    /** Direct journeys home, by the latest departure. */
    private static Map<String, Journey> departures(Timetable timetable, LocalDate date, String homeId, int until) {
        return journeys(timetable, new GraphRouter(timetable, date, 0).latestDepartures(homeId, 0, until, 0));
    }

    private static Map<String, Journey> journeys(Timetable timetable, JourneySearch search) {
        return timetable.stations().stream().map(Station::id).filter(search::reaches)
                .collect(Collectors.toMap(id -> id, search::journey));
    }

    private static Participant stays(String name, String stationId, String from, String until) {
        return new Participant(name, stationId, stationId, at(from), at(until), 1);
    }

    private static MeetingResult plan(Timetable timetable, LocalDate date, int minutes, Participant... people) {
        return new MeetingPlanner(snapshot(timetable)).findMeetings(date, List.of(people), minutes * 60, 0);
    }

    private static Outcome outcome(Timetable timetable, LocalDate date, int minimumSeconds) {
        List<Participant> people = List.of(
                new Participant("P", "M", "M", at("09:00:00"), at("12:00:00"), 0),
                new Participant("Q", "X", "X", at("09:50:00"), at("12:00:00"), 0));
        return new MeetingPlanner(snapshot(timetable)).findMeetings(date, people, minimumSeconds, 0).outcome();
    }

    private static Service service(String id, Set<DayOfWeek> days, Set<LocalDate> added, Set<LocalDate> removed) {
        return new Service(id, days, LocalDate.of(2027, 1, 1), LocalDate.of(2027, 12, 31), added, removed);
    }

    private static int at(String time) {
        return ServiceTime.parse(time);
    }
}
