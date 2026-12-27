package com.lasttrainhome;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lasttrainhome.planning.Itinerary;
import com.lasttrainhome.planning.Meeting;
import com.lasttrainhome.planning.MeetingPlanner;
import com.lasttrainhome.planning.MeetingResult;
import com.lasttrainhome.planning.MeetingResult.Outcome;
import com.lasttrainhome.planning.Participant;
import com.lasttrainhome.routing.Ride;
import com.lasttrainhome.transit.DatasetSettings;
import com.lasttrainhome.transit.GtfsReader;
import com.lasttrainhome.transit.ServiceTime;
import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Runs the engine on the sample timetables and compares it with expected-results.json.
 * The Python verifier checks the same file, so the two implementations check each other.
 */
class ParkLakeAcceptanceTest {

    private static final int TWO_MINUTES = 120;
    private static final DatasetSettings SAMPLE =
            DatasetSettings.simulation("Simulation · sample timetable", "Fictional timetable in this repository", 180);
    private static final Path FIXTURES = Path.of("..", "fixtures");

    static Stream<Arguments> scenariosWithAndWithoutChanges() throws IOException {
        return expectedResults().get("scenarios").findValuesAsText("id").stream()
                .flatMap(id -> Stream.of(Arguments.of(id, 0), Arguments.of(id, 3)));
    }

    /** No train meets another in these timetables, so allowing changes must not alter the answers. */
    @ParameterizedTest(name = "{0}, up to {1} changes")
    @MethodSource("scenariosWithAndWithoutChanges")
    void matchesTheExpectedResult(String id, int maxChanges) throws IOException {
        JsonNode scenario = scenario(id);
        JsonNode expected = scenario.get("expected");
        MeetingPlanner planner = planner(scenario);
        List<Participant> people = participants(scenario, maxChanges);
        int minimumSeconds = scenario.get("minimumMinutes").asInt() * 60;

        LocalDate date = LocalDate.parse(expectedResults().get("date").asText());

        MeetingResult result = planner.findMeetings(date, people, minimumSeconds, TWO_MINUTES);
        List<Meeting> meetings = result.meetings();
        assertTrue(result.complete());
        assertEquals(SAMPLE, result.dataset().settings());
        assertEquals(scenario.get("timetable").asText().equals("park-lake") ? "park-lake-8-trips" : "park-lake-9-trips",
                result.dataset().feedVersion().orElseThrow());
        print(id, meetings);

        if (expected.get("outcome").asText().equals("FEASIBLE")) {
            assertRanking(expected.get("ranking"), meetings);
            return;
        }
        assertEquals(Outcome.NO_MEETING, result.outcome());
        assertEquals(List.of(), meetings);
        Meeting longest = planner.findMeetings(date, people, 1, TWO_MINUTES).meetings().getFirst();
        assertEquals(expected.get("bestStation").asText(), longest.station().id());
        assertEquals(expected.get("bestMinutes").asInt() * 60, longest.durationSeconds());

        // The engine does not search for helpful changes yet, so apply the listed ones and check the outcome.
        for (JsonNode relaxation : expected.get("relaxations")) {
            List<Meeting> relaxed = planner.findMeetings(date, relax(people, relaxation), minimumSeconds, TWO_MINUTES).meetings();
            print(id + ", after the change", relaxed);
            assertEquals(relaxation.get("station").asText(), relaxed.getFirst().station().id());
            assertEquals(relaxation.get("minutes").asInt() * 60, relaxed.getFirst().durationSeconds());
        }
    }

    private static void assertRanking(JsonNode expected, List<Meeting> actual) {
        assertEquals(expected.size(), actual.size());
        for (int i = 0; i < actual.size(); i++) {
            Meeting meeting = actual.get(i);
            JsonNode option = expected.get(i);
            assertEquals(option.get("station").asText(), meeting.station().id());
            assertEquals(option.get("start").asText(), ServiceTime.format(meeting.start()));
            assertEquals(option.get("end").asText(), ServiceTime.format(meeting.end()));
            assertEquals(option.get("minutes").asInt() * 60, meeting.durationSeconds());
            for (Itinerary itinerary : meeting.itineraries()) {
                List<String> trips = Stream.of(itinerary.outbound(), itinerary.homeward())
                        .flatMap(journey -> journey.rides().stream())
                        .map(Ride::tripId)
                        .toList();
                List<String> expectedTrips = new ArrayList<>();
                option.get("trips").get(itinerary.participant().name()).forEach(trip -> expectedTrips.add(trip.asText()));
                assertEquals(expectedTrips, trips);
            }
        }
    }

    private static List<Participant> relax(List<Participant> people, JsonNode relaxation) {
        int seconds = relaxation.get("byMinutes").asInt() * 60;
        boolean laterDeadline = relaxation.get("change").asText().equals("homeBy");
        return people.stream()
                .map(p -> !p.name().equals(relaxation.get("person").asText()) ? p
                        : new Participant(p.name(), p.originId(), p.homeId(),
                                laterDeadline ? p.availableFrom() : p.availableFrom() - seconds,
                                laterDeadline ? p.homeBy() + seconds : p.homeBy(), p.maxChanges()))
                .toList();
    }

    private static List<Participant> participants(JsonNode scenario, int maxChanges) throws IOException {
        List<Participant> people = new ArrayList<>();
        expectedResults().get("people").properties().forEach(entry -> {
            JsonNode person = entry.getValue();
            JsonNode override = scenario.path("overrides").path(entry.getKey());
            people.add(new Participant(entry.getKey(), person.get("origin").asText(), person.get("home").asText(),
                    ServiceTime.parse(override.path("availableFrom").asText(person.get("availableFrom").asText())),
                    ServiceTime.parse(override.path("homeBy").asText(person.get("homeBy").asText())), maxChanges));
        });
        return people;
    }

    private static MeetingPlanner planner(JsonNode scenario) throws IOException {
        Path zipFile = FIXTURES.resolve(scenario.get("timetable").asText() + ".zip");
        return new MeetingPlanner(new GtfsReader(SAMPLE).read(zipFile));
    }

    private static JsonNode scenario(String id) throws IOException {
        for (JsonNode scenario : expectedResults().get("scenarios")) {
            if (scenario.get("id").asText().equals(id)) {
                return scenario;
            }
        }
        throw new IllegalArgumentException("Unknown scenario " + id);
    }

    private static JsonNode expectedResults() throws IOException {
        return new ObjectMapper().readTree(FIXTURES.resolve("expected-results.json").toFile());
    }

    private static void print(String title, List<Meeting> meetings) {
        System.out.println(title + (meetings.isEmpty() ? ": no station qualifies" : ""));
        for (Meeting meeting : meetings) {
            System.out.printf("  %s %s to %s, %d minutes%n", meeting.station().name(),
                    ServiceTime.format(meeting.start()), ServiceTime.format(meeting.end()),
                    meeting.durationSeconds() / 60);
        }
    }
}
