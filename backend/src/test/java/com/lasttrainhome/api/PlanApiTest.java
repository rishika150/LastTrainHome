package com.lasttrainhome.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lasttrainhome.api.Browser.Reply;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.StreamSupport;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;

class PlanApiTest extends ApiTest {

    @Test
    void returnsTheBestStationsWithCompleteJourneys() {
        Group group = createGroup(75);
        Browser asha = join(group, personA());
        join(group, personB());
        JsonNode plan = plan(group, asha);

        assertEquals("FOUND", plan.get("outcome").asString());
        assertEquals(group.revision(), plan.get("revision").asLong());
        assertEquals(List.of("PARK", "LAKE"), texts(plan.get("recommendations"), "/station/id"));
        assertTrue(plan.get("noMeeting").isNull());
        assertTrue(plan.get("complete").asBoolean());
        assertEquals(List.of("SIMULATION", "ASSUMED_WALKING_TIMES"), texts(plan.get("warnings"), "/code"));
        assertEquals(browser().get("/api/dataset").body().get("version"), plan.get("dataset").get("version"));

        JsonNode park = plan.get("recommendations").get(0);
        assertEquals("2027-01-15T18:30:00+05:30", park.get("start").asString());
        assertEquals("2027-01-15T20:00:00+05:30", park.get("end").asString());
        assertEquals(90 * 60, park.get("durationSeconds").asInt());
        assertEquals(65 * 60, park.get("longestReservedSeconds").asInt());
        JsonNode first = park.get("itineraries").get(0);
        JsonNode second = park.get("itineraries").get(1);
        assertEquals(List.of("Asha", "Bilal"), List.of(first.get("name").asString(), second.get("name").asString()));
        assertEquals(second.get("memberId"), park.get("startSetBy").get(0));
        assertEquals(first.get("memberId"), park.get("endSetBy").get(0));

        JsonNode home = first.get("homeward");
        assertEquals("Park", home.get("from").get("name").asString());
        assertEquals("North", home.get("to").get("name").asString());
        assertEquals("2027-01-15T20:35:00+05:30", home.get("arrival").asString());
        assertEquals(35 * 60, home.get("durationSeconds").asInt());
        JsonNode ride = home.get("rides").get(0);
        assertEquals("PARK_NORTH_2000", ride.get("tripId").asString());
        assertEquals("2027-01-15", ride.get("serviceDate").asString());
        assertEquals("Park to North", ride.get("line").get("name").asString());
        assertTrue(ride.get("line").get("color").isNull());
        assertEquals("North", ride.get("towards").get("name").asString());
        assertTrue(ride.get("stops").get(0).get("platform").isNull());
        assertEquals(2, ride.get("stops").size());
    }

    @Test
    void anImpossibleRequestIsAnAnswerAndNotAnError() {
        Group group = createGroup(95);
        Browser asha = join(group, personA());
        join(group, personB());
        JsonNode plan = plan(group, asha);

        assertEquals("TOO_SHORT", plan.get("outcome").asString());
        assertEquals(0, plan.get("recommendations").size());
        JsonNode reason = plan.get("noMeeting");
        assertEquals("PARK", reason.get("closest").get("station").get("id").asString());
        assertEquals(5 * 60, reason.get("shortfallSeconds").asInt());
        assertEquals(0, reason.get("suggestions").size());
    }

    @Test
    void aSuggestionWorksWhenItIsFollowed() {
        useTimetable(NINE_TRIPS);
        Group group = createGroup(95);
        Browser asha = join(group, personA());
        join(group, personB());
        JsonNode suggestion = plan(group, asha).get("noMeeting").get("suggestions").get(0);
        assertEquals("HOME_LATER", suggestion.get("change").asString());
        assertEquals("2027-01-15T20:45:00+05:30", suggestion.get("original").asString());
        assertEquals("2027-01-15T20:50:00+05:30", suggestion.get("suggested").asString());
        assertEquals(100 * 60, suggestion.get("durationSeconds").asInt());

        asha.change("PUT", memberPath(group, asha), with(personA(), "homeBy", "20:50"), group.revision());
        assertEquals(100 * 60, plan(group, asha).get("recommendations").get(0).get("durationSeconds").asInt());
    }

    @Test
    void recalculatesAfterSomeoneIsLate() {
        Group group = createGroup(75);
        join(group, personA());
        Browser bilal = join(group, personB());
        assertEquals(List.of("PARK", "LAKE"), texts(plan(group, bilal).get("recommendations"), "/station/id"));

        bilal.change("PUT", memberPath(group, bilal), with(personB(), "availableFrom", "18:16"), group.revision());
        assertEquals(List.of("LAKE"), texts(plan(group, bilal).get("recommendations"), "/station/id"));
    }

    @Test
    void describesChangesAssumedWalksAndMissedConnections(@TempDir Path folder) throws IOException {
        useTimetable(feed(folder, Map.of(
                "OUT", "X 18:00,M 18:20", "BACK-1", "M 23:30,C 23:40", "BACK-2", "C 23:50,X 24:10", "LAST", "C 24:20,X 24:40")));
        Group group = createGroup(60);
        join(group, member("Mina", "M", "M", "18:00", "23:59"));
        Browser xavier = browser();
        Map<String, Object> late = with(with(with(member("Xavier", "X", "X", "17:50", "00:45"), "homeByNextDay", true),
                "maxChanges", 1), "homeBy", "00:45");
        assertEquals(201, xavier.post(group.path() + "/members", joining(group, late)).status());
        JsonNode itinerary = plan(group, xavier).get("recommendations").get(0).get("itineraries").get(1);

        JsonNode home = itinerary.get("homeward");
        assertEquals("2027-01-16T00:10:00+05:30", home.get("arrival").asString());
        JsonNode change = home.get("changes").get(0);
        assertEquals("C", change.get("station").get("id").asString());
        assertEquals(180, change.get("walkingSeconds").asInt());
        assertEquals(420, change.get("waitingSeconds").asInt());
        assertTrue(change.get("walkAssumed").asBoolean());
        JsonNode missed = itinerary.get("missedConnections").get(0);
        assertEquals("BACK-2", missed.get("missedTripId").asString());
        assertEquals("2027-01-16T00:40:00+05:30", missed.get("fallback").get("arrival").asString());
        assertEquals("2027-01-15", missed.get("fallback").get("rides").get(0).get("serviceDate").asString());
    }

    @Test
    void warnsWhenTheTimetableDoesNotCoverTheWholeTime() {
        Browser host = browser();
        Reply created = host.post("/api/groups", settings("2027-12-31", 60, 0));
        String link = created.body().get("invitationUrl").asString();
        Group group = new Group("/api/groups/" + created.body().get("group").get("id").asString(),
                link.substring(link.lastIndexOf('.') + 1), host);
        join(group, with(with(personA(), "homeBy", "06:00"), "homeByNextDay", true));
        join(group, personB());
        JsonNode plan = plan(group, host);

        assertFalse(plan.get("complete").asBoolean());
        assertTrue(texts(plan.get("warnings"), "/code").contains("INCOMPLETE_COVERAGE"));
    }

    @Test
    void planningNeedsTwoMembersAndStationsThatStillExist(@TempDir Path folder) throws IOException {
        Group group = createGroup(75);
        assertEquals("TOO_FEW_MEMBERS", group.host().post(group.path() + "/recommendations", null).code());
        Browser asha = join(group, personA());
        assertEquals(409, asha.post(group.path() + "/recommendations", null).status());
        join(group, personB());

        useTimetable(feed(folder, Map.of("T", "WEST 18:00,NORTH 18:20")));
        Reply reply = asha.post(group.path() + "/recommendations", null);
        assertEquals("STATION_NOT_IN_TIMETABLE", reply.code());
        assertTrue(reply.body().get("detail").asString().contains("Bilal must choose a station again"));
    }

    private JsonNode plan(Group group, Browser person) {
        Reply reply = person.post(group.path() + "/recommendations", null);
        assertEquals(200, reply.status(), reply.response().body());
        return reply.body();
    }

    private static List<String> texts(JsonNode array, String pointer) {
        return StreamSupport.stream(array.spliterator(), false).map(element -> element.at(pointer).asString()).toList();
    }

    /** Each trip is written "X 18:00,M 18:20". */
    static Path feed(Path folder, Map<String, String> trips) throws IOException {
        StringBuilder stops = new StringBuilder("stop_id,stop_name\n");
        trips.values().stream().flatMap(stop -> java.util.Arrays.stream(stop.split(","))).map(stop -> stop.split(" ")[0])
                .distinct().forEach(id -> stops.append(id).append(",Station ").append(id).append('\n'));
        StringBuilder tripRows = new StringBuilder("route_id,service_id,trip_id\n");
        StringBuilder times = new StringBuilder("trip_id,arrival_time,departure_time,stop_id,stop_sequence\n");
        trips.forEach((id, calls) -> {
            tripRows.append("R,D,").append(id).append('\n');
            int sequence = 0;
            for (String call : calls.split(",")) {
                String[] parts = call.split(" ");
                times.append(String.join(",", id, parts[1] + ":00", parts[1] + ":00", parts[0], String.valueOf(++sequence))).append('\n');
            }
        });
        Path file = folder.resolve("feed.zip");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(file))) {
            for (Map.Entry<String, String> entry : Map.of(
                    "agency.txt", "agency_name,agency_timezone\nMetro,Asia/Kolkata\n", "routes.txt", "route_id,route_type\nR,1\n",
                    "calendar.txt", "service_id,monday,tuesday,wednesday,thursday,friday,saturday,sunday,start_date,end_date\n"
                            + "D,1,1,1,1,1,1,1,20270101,20271231\n",
                    "stops.txt", stops.toString(), "trips.txt", tripRows.toString(), "stop_times.txt", times.toString()).entrySet()) {
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                zip.write(entry.getValue().getBytes(StandardCharsets.UTF_8));
            }
        }
        return file;
    }
}
