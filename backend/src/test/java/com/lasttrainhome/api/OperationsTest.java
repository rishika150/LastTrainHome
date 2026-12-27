package com.lasttrainhome.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lasttrainhome.api.Browser.Reply;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalManagementPort;
import tools.jackson.databind.JsonNode;

/** Checks health, diagnostics, the timetable refresh and the API description. */
class OperationsTest extends ApiTest {

    @LocalManagementPort
    private int managementPort;

    @Test
    void thePublicPortSaysOnlyWhetherTheApplicationIsReady() {
        for (String path : List.of("/livez", "/readyz")) {
            assertEquals(200, browser().get(path).status());
            assertEquals("{\"status\":\"UP\"}", browser().get(path).response().body());
        }
    }

    @Test
    void anOperatorCanSeeAndRefreshTheTimetable() throws IOException {
        Browser operator = new Browser(managementPort);
        String before = operator.get("/actuator/timetable").body().get("version").asString();
        assertEquals("UP", operator.get("/actuator/health").body().at("/components/timetable/status").asString());

        Files.writeString(TIMETABLE, "not a timetable");
        JsonNode failed = operator.send("POST", "/actuator/timetable", null, Map.of()).body();
        assertFalse(failed.get("refreshed").asBoolean());
        assertTrue(failed.get("problem").asString().contains("Cannot read"));
        assertEquals(before, browser().get("/api/dataset").body().get("version").asString(), "the old one stays in use");

        Files.write(TIMETABLE, Files.readAllBytes(NINE_TRIPS));
        String after = operator.send("POST", "/actuator/timetable", null, Map.of()).body().get("version").asString();
        assertFalse(before.equals(after));
        assertEquals(after, browser().get("/api/dataset").body().get("version").asString());
    }

    @Test
    void metricsCountPlansAndRefusedRequestsWithoutIdentifyingAnyone() {
        Group group = createGroup(75);
        Browser asha = join(group, personA());
        join(group, personB());
        asha.post(group.path() + "/recommendations", null);
        asha.post(group.path() + "/recommendations", null);
        asha.change("PUT", memberPath(group, asha), personA(), 1);

        Browser operator = new Browser(managementPort);
        assertTrue(operator.get("/actuator/metrics/planning.duration?tag=outcome:FOUND").body()
                .at("/measurements/0/value").asDouble() >= 1);
        assertTrue(operator.get("/actuator/metrics/requests.refused?tag=code:STALE_REVISION").body()
                .at("/measurements/0/value").asDouble() >= 1);
        for (String cache : List.of("graph", "search")) {
            assertTrue(operator.get("/actuator/metrics/router.cache.requests?tag=result:hit&tag=cache:" + cache).body()
                    .at("/measurements/0/value").asDouble() >= 1);
        }
        assertEquals(1, operator.get("/actuator/metrics/timetable.available").body().at("/measurements/0/value").asInt());
        String requests = operator.get("/actuator/metrics/http.server.requests").response().body();
        assertTrue(requests.contains("/api/groups/{groupId}"));
        assertFalse(requests.contains(GroupApiTest.id(group)));
    }

    @Test
    void theApiDescriptionCoversEveryOperation() {
        Reply reply = browser().get("/v3/api-docs");
        assertEquals(200, reply.status());
        JsonNode paths = reply.body().get("paths");
        Map<String, List<String>> expected = Map.ofEntries(
                Map.entry("/api/csrf", List.of("get")), Map.entry("/api/dataset", List.of("get")),
                Map.entry("/api/stations", List.of("get")), Map.entry("/api/groups", List.of("post")),
                Map.entry("/api/groups/{groupId}", List.of("get")), Map.entry("/api/groups/{groupId}/settings", List.of("put")),
                Map.entry("/api/groups/{groupId}/close", List.of("post")),
                Map.entry("/api/groups/{groupId}/invitation", List.of("post")),
                Map.entry("/api/groups/{groupId}/invitation/preview", List.of("post")),
                Map.entry("/api/groups/{groupId}/members", List.of("post")),
                Map.entry("/api/groups/{groupId}/members/{memberId}", List.of("put", "delete")),
                Map.entry("/api/groups/{groupId}/recommendations", List.of("post")));

        assertEquals(expected.size(), paths.size());
        expected.forEach((path, methods) -> methods.forEach(method -> {
            JsonNode operation = paths.get(path).get(method);
            assertTrue(operation.hasNonNull("summary"), path);
            assertFalse(operation.toString().contains("Principal"), path);
        }));
        assertEquals("18:00", reply.body().at("/components/schemas/Member/properties/availableFrom/example").asString());
    }
}
