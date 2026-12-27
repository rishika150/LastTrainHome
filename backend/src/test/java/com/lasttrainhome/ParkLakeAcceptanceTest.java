package com.lasttrainhome;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.lasttrainhome.planning.Itinerary;
import com.lasttrainhome.planning.Meeting;
import com.lasttrainhome.planning.MeetingPlanner;
import com.lasttrainhome.planning.MeetingResult;
import com.lasttrainhome.planning.MeetingResult.Outcome;
import com.lasttrainhome.planning.Obstacle;
import com.lasttrainhome.planning.Participant;
import com.lasttrainhome.planning.Suggestion;
import com.lasttrainhome.planning.Suggestion.Constraint;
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
            DatasetSettings.simulation("Simulation mode · Sample timetable", "Fictional timetable in this repository", 180);
    private static final Path FIXTURES = Path.of("..", "fixtures");

    static Stream<Arguments> scenariosWithAndWithoutChanges() throws IOException {
        return expectedResults().get("scenarios").findValuesAsString("id").stream()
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

        LocalDate date = LocalDate.parse(expectedResults().get("date").asString());

        MeetingResult result = planner.findMeetings(date, people, minimumSeconds, TWO_MINUTES);
        List<Meeting> meetings = result.meetings();
        assertTrue(result.complete());
        assertEquals(SAMPLE, result.dataset().settings());
        assertEquals(scenario.get("timetable").asString().equals("park-lake") ? "park-lake-8-trips" : "park-lake-9-trips",
                result.dataset().feedVersion().orElseThrow());
        print(id, meetings);

        if (expected.get("outcome").asString().equals("FEASIBLE")) {
            assertRanking(expected.get("ranking"), meetings);
            return;
        }
        assertEquals(Outcome.TOO_SHORT, result.outcome());
        assertEquals(List.of(), meetings);
        Obstacle obstacle = result.obstacle().orElseThrow();
        assertEquals(expected.get("bestStation").asString(), obstacle.closest().orElseThrow().station().id());
        assertEquals(expected.get("bestMinutes").asInt() * 60, obstacle.closest().orElseThrow().durationSeconds());
        assertEquals(expected.get("shortfallMinutes").asInt() * 60, obstacle.shortfallSeconds().orElseThrow());
        assertSuggestions(expected.get("relaxations"), obstacle.suggestions(), people);

        // Each suggestion must work when the request is made again with it.
        for (Suggestion suggestion : obstacle.suggestions()) {
            Meeting meeting = planner.findMeetings(date, apply(people, suggestion), minimumSeconds, TWO_MINUTES)
                    .meetings().getFirst();
            print(id + ", after the change", List.of(meeting));
            assertEquals(suggestion.station(), meeting.station());
            assertEquals(suggestion.durationSeconds(), meeting.durationSeconds());
        }
    }

    private static void assertSuggestions(JsonNode expected, List<Suggestion> actual, List<Participant> people) {
        assertEquals(expected.size(), actual.size());
        for (int i = 0; i < actual.size(); i++) {
            Suggestion suggestion = actual.get(i);
            JsonNode relaxation = expected.get(i);
            boolean later = relaxation.get("change").asString().equals("homeBy");
            assertEquals(relaxation.get("person").asString(), suggestion.participant());
            assertEquals(later ? Constraint.HOME_LATER : Constraint.AVAILABLE_EARLIER, suggestion.constraint());
            assertEquals(relaxation.get("byMinutes").asInt() * 60,
                    Math.abs(suggestion.suggestedTime() - suggestion.originalTime()));
            assertEquals(relaxation.get("station").asString(), suggestion.station().id());
            assertEquals(relaxation.get("minutes").asInt() * 60, suggestion.durationSeconds());
        }
    }

    private static void assertRanking(JsonNode expected, List<Meeting> actual) {
        assertEquals(expected.size(), actual.size());
        for (int i = 0; i < actual.size(); i++) {
            Meeting meeting = actual.get(i);
            JsonNode option = expected.get(i);
            assertEquals(option.get("station").asString(), meeting.station().id());
            assertEquals(option.get("start").asString(), ServiceTime.format(meeting.start()));
            assertEquals(option.get("end").asString(), ServiceTime.format(meeting.end()));
            assertEquals(option.get("minutes").asInt() * 60, meeting.durationSeconds());
            assertEquals(texts(option.get("startSetBy")), meeting.startSetBy());
            assertEquals(texts(option.get("endSetBy")), meeting.endSetBy());
            for (Itinerary itinerary : meeting.itineraries()) {
                assertEquals(option.get("reservedMinutes").get(itinerary.participant().name()).asInt() * 60,
                        itinerary.reservedSeconds());
                List<String> trips = Stream.of(itinerary.outbound(), itinerary.homeward())
                        .flatMap(journey -> journey.rides().stream())
                        .map(Ride::tripId)
                        .toList();
                assertEquals(texts(option.get("trips").get(itinerary.participant().name())), trips);
            }
        }
    }

    private static List<String> texts(JsonNode array) {
        List<String> texts = new ArrayList<>();
        array.forEach(text -> texts.add(text.asString()));
        return texts;
    }

    private static List<Participant> apply(List<Participant> people, Suggestion suggestion) {
        boolean later = suggestion.constraint() == Constraint.HOME_LATER;
        return people.stream()
                .map(p -> !p.name().equals(suggestion.participant()) ? p
                        : new Participant(p.name(), p.originId(), p.homeId(),
                                later ? p.availableFrom() : suggestion.suggestedTime(),
                                later ? suggestion.suggestedTime() : p.homeBy(), p.maxChanges()))
                .toList();
    }

    private static List<Participant> participants(JsonNode scenario, int maxChanges) throws IOException {
        List<Participant> people = new ArrayList<>();
        expectedResults().get("people").properties().forEach(entry -> {
            JsonNode person = entry.getValue();
            JsonNode override = scenario.path("overrides").path(entry.getKey());
            people.add(new Participant(entry.getKey(), person.get("origin").asString(), person.get("home").asString(),
                    ServiceTime.parse(override.path("availableFrom").asString(person.get("availableFrom").asString())),
                    ServiceTime.parse(override.path("homeBy").asString(person.get("homeBy").asString())), maxChanges));
        });
        return people;
    }

    private static MeetingPlanner planner(JsonNode scenario) throws IOException {
        Path zipFile = FIXTURES.resolve(scenario.get("timetable").asString() + ".zip");
        return new MeetingPlanner(new GtfsReader(SAMPLE).read(zipFile));
    }

    private static JsonNode scenario(String id) throws IOException {
        for (JsonNode scenario : expectedResults().get("scenarios")) {
            if (scenario.get("id").asString().equals(id)) {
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
