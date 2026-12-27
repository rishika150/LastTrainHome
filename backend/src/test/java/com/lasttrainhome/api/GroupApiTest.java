package com.lasttrainhome.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lasttrainhome.api.Browser.Reply;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;

class GroupApiTest extends ApiTest {

    @Test
    void aHostCreatesAGroupAndOthersJoinThroughTheLink() {
        Browser host = browser();
        Reply created = host.post("/api/groups", settings("2027-01-15", 75, 2));
        assertEquals(201, created.status());
        String link = created.body().get("invitationUrl").asString();
        String id = created.body().get("group").get("id").asString();
        assertTrue(link.startsWith("http://localhost:5173/join#" + id + "."), link);
        assertEquals("/api/groups/" + id, created.response().headers().firstValue("Location").orElseThrow());
        assertEquals("HOST", created.body().get("group").get("you").get("role").asString());
        assertTrue(created.body().get("group").get("you").get("memberId").isNull());

        Group group = new Group("/api/groups/" + id, link.substring(link.lastIndexOf('.') + 1), host);
        Browser guest = browser();
        Reply preview = guest.post(group.path() + "/invitation/preview", Map.of("invitation", group.invitation()));
        assertEquals(200, preview.status());
        assertEquals(8, preview.body().get("placesLeft").asInt());
        assertTrue(preview.body().get("visibility").asString().contains("Everyone in the group can see"));

        Reply joined = guest.post(group.path() + "/members", joining(group, personA()));
        assertEquals(201, joined.status());
        assertEquals("\"2\"", joined.response().headers().firstValue("ETag").orElseThrow());
        assertEquals("MEMBER", joined.body().get("you").get("role").asString());

        JsonNode member = host.get(group.path()).body().get("members").get(0);
        assertEquals(joined.body().get("you").get("memberId"), member.get("id"));
        assertEquals("Asha", member.get("name").asString());
        assertEquals("18:00", member.get("availableFrom").asString());
        assertEquals("20:45", member.get("homeBy").asString());
        assertFalse(member.get("homeByNextDay").asBoolean());
    }

    @Test
    void aHostCanAlsoTakePartAndStopWithoutLosingTheGroup() {
        Group group = createGroup(75);
        String credential = group.host().credential();
        Reply joined = group.host().post(group.path() + "/members", Map.of("member", personA()));
        assertEquals(201, joined.status());
        assertEquals("HOST", joined.body().get("you").get("role").asString());
        assertEquals(credential, group.host().credential(), "the host keeps the same credential");
        assertEquals("ALREADY_JOINED", group.host().post(group.path() + "/members", Map.of("member", personB())).code());

        Reply left = group.host().change("DELETE", memberPath(group, group.host()), null, joined.revision());
        assertEquals(204, left.status());
        Reply after = group.host().get(group.path());
        assertEquals("HOST", after.body().get("you").get("role").asString());
        assertEquals(0, after.body().get("members").size());
        assertEquals(201, group.host().post(group.path() + "/members", Map.of("member", personA())).status());
    }

    @Test
    void optionalValuesHaveTheDocumentedDefaults() {
        Browser host = browser();
        JsonNode created = host.post("/api/groups", Map.of("travelDate", "2027-01-15", "minimumMinutes", 1)).body().get("group");
        assertEquals(2, created.get("bufferMinutes").asInt());

        Map<String, Object> shortest = with(with(personA(), "homeStationId", null), "maxChanges", null);
        JsonNode member = host.post("/api/groups/" + created.get("id").asString() + "/members", Map.of("member", shortest))
                .body().get("members").get(0);
        assertEquals("WEST", member.get("homeStationId").asString());
        assertEquals(2, member.get("maxChanges").asInt());
    }

    @Test
    void membersChangeOnlyTheirOwnDetails() {
        Group group = createGroup(75);
        Browser asha = join(group, personA());
        Browser bilal = join(group, personB());
        long revision = group.revision();

        Reply changed = asha.change("PUT", memberPath(group, asha), with(personA(), "homeBy", "20:50"), revision);
        assertEquals(200, changed.status());
        assertEquals(revision + 1, changed.revision());
        assertEquals("20:50", changed.body().get("members").get(0).get("homeBy").asString());

        String ashasPath = memberPath(group, asha);
        assertEquals("OTHER_MEMBER", bilal.change("PUT", ashasPath, personA(), revision + 1).code());
        assertEquals("OTHER_MEMBER", group.host().change("PUT", ashasPath, personA(), revision + 1).code());
        assertEquals(403, bilal.change("DELETE", ashasPath, null, revision + 1).status());
        assertEquals("20:50", group.host().get(group.path()).body().get("members").get(0).get("homeBy").asString());
    }

    @Test
    void onlyTheHostManagesTheGroup() {
        Group group = createGroup(75);
        Browser member = join(group, personA());
        long revision = group.revision();

        assertEquals("HOST_ONLY", member.change("PUT", group.path() + "/settings", settings("2027-01-16", 60, 0), revision).code());
        assertEquals("HOST_ONLY", member.change("POST", group.path() + "/close", null, revision).code());
        assertEquals("HOST_ONLY", member.post(group.path() + "/invitation", null).code());

        Reply changed = group.host().change("PUT", group.path() + "/settings", settings("2027-01-16", 60, 0), revision);
        assertEquals(200, changed.status());
        assertEquals("2027-01-16", changed.body().get("travelDate").asString());
        assertEquals(revision + 1, changed.revision());
    }

    @Test
    void aRemovedMemberLosesAccessAtOnce() {
        Group group = createGroup(75);
        Browser asha = join(group, personA());
        assertEquals(204, group.host().change("DELETE", memberPath(group, asha), null, group.revision()).status());

        assertEquals(401, asha.get(group.path()).status());
        assertEquals("NO_ACCESS", asha.get(group.path()).code());
        assertEquals(401, asha.post(group.path() + "/recommendations", null).status());
        assertEquals(0, sql.queryForObject("select count(*) from access_grant where role = 'MEMBER' and group_id = ?::uuid",
                Integer.class, id(group)));
        assertEquals(201, asha.post(group.path() + "/members", joining(group, personA())).status(), "a valid link still works");
    }

    @Test
    void leavingRemovesTheCredentialFromTheBrowser() {
        Group group = createGroup(75);
        Browser asha = join(group, personA());
        assertNotNull(asha.credential());
        assertEquals(204, asha.change("DELETE", memberPath(group, asha), null, group.revision()).status());
        assertNull(asha.credential());
        assertEquals("MEMBER_NOT_FOUND",
                group.host().change("DELETE", group.path() + "/members/" + UUID.randomUUID(), null, group.revision()).code());
    }

    @Test
    void knowingIdentifiersOrNamesGivesNoAccess() {
        Group group = createGroup(75);
        join(group, personA());
        Group other = createGroup(75);

        assertEquals(401, browser().get(group.path()).status());
        assertEquals(401, browser().get("/api/groups/" + UUID.randomUUID()).status(), "the same answer when there is no such group");
        // A credential for one group, sent to another on purpose. A browser would not send it there.
        Map<String, String> stolen = Map.of("Cookie", "group_access=" + other.host().credential());
        assertEquals(401, browser().send("GET", group.path(), null, stolen).status());
        assertEquals(401, browser().send("GET", group.path(), null, Map.of("Cookie", "group_access=guess")).status());
    }

    @Test
    void anInvitationAllowsOnlyJoiningAndCanBeReplaced() {
        Group group = createGroup(75);
        Map<String, String> asCredential = Map.of("Cookie", "group_access=" + group.invitation());
        assertEquals(401, browser().send("GET", group.path(), null, asCredential).status());

        Browser asha = join(group, personA());
        String url = group.host().post(group.path() + "/invitation", null).body().get("invitationUrl").asString();
        assertEquals("INVITATION_INVALID", browser().post(group.path() + "/members", joining(group, personB())).code());
        assertEquals("INVITATION_INVALID",
                browser().post(group.path() + "/invitation/preview", Map.of("invitation", group.invitation())).code());
        assertEquals("INVITATION_INVALID", browser().post(group.path() + "/members", Map.of("member", personB())).code());
        assertEquals("INVITATION_INVALID",
                browser().post("/api/groups/" + UUID.randomUUID() + "/members", joining(group, personB())).code());

        Group renewed = new Group(group.path(), url.substring(url.lastIndexOf('.') + 1), group.host());
        join(renewed, personB());
        assertEquals(200, asha.get(group.path()).status(), "members keep their access");
    }

    @Test
    void aGroupHasAtMostEightMembersWithDifferentNames() {
        Group group = createGroup(75);
        for (int i = 1; i <= 8; i++) {
            join(group, with(personA(), "name", "Person " + i));
        }
        Reply ninth = browser().post(group.path() + "/members", joining(group, personA()));
        assertEquals(409, ninth.status());
        assertEquals("GROUP_FULL", ninth.code());

        Group small = createGroup(75);
        Browser asha = join(small, personA());
        join(small, personB());
        assertEquals("NAME_TAKEN", browser().post(small.path() + "/members", joining(small, with(personA(), "name", " ASHA "))).code());
        assertEquals("NAME_TAKEN",
                asha.change("PUT", memberPath(small, asha), with(personA(), "name", "bilal"), small.revision()).code());
        assertEquals(200, asha.change("PUT", memberPath(small, asha), with(personA(), "name", "asha"), small.revision()).status());
    }

    @Test
    void aClosedGroupCanBeReadButNotChanged() {
        Group group = createGroup(75);
        Browser asha = join(group, personA());
        join(group, personB());
        Reply closed = group.host().change("POST", group.path() + "/close", null, group.revision());
        assertEquals(200, closed.status());
        assertTrue(closed.body().get("closed").asBoolean());

        long revision = closed.revision();
        assertEquals("GROUP_CLOSED", asha.change("PUT", memberPath(group, asha), personA(), revision).code());
        assertEquals("GROUP_CLOSED", asha.change("DELETE", memberPath(group, asha), null, revision).code());
        assertEquals("GROUP_CLOSED", group.host().change("PUT", group.path() + "/settings", settings("2027-01-15", 60, 0), revision).code());
        assertEquals("GROUP_CLOSED", group.host().change("POST", group.path() + "/close", null, revision).code());
        assertEquals("GROUP_CLOSED", group.host().post(group.path() + "/invitation", null).code());
        assertEquals("GROUP_CLOSED",
                browser().post(group.path() + "/members", joining(group, with(personA(), "name", "Late"))).code());
        assertEquals(200, asha.get(group.path()).status());
        assertEquals("FOUND", asha.post(group.path() + "/recommendations", null).body().get("outcome").asString());
    }

    @Test
    void changesNeedTheCurrentRevision() {
        Group group = createGroup(75);
        Browser asha = join(group, personA());
        String path = memberPath(group, asha);
        long revision = group.revision();

        assertEquals(428, asha.change("PUT", path, personA(), Map.of()).status());
        assertEquals("REVISION_REQUIRED", asha.change("PUT", path, personA(), Map.of()).code());
        assertEquals(400, asha.change("PUT", path, personA(), Map.of("If-Match", "*")).status());
        join(group, personB());
        Reply stale = asha.change("PUT", path, personA(), revision);
        assertEquals(409, stale.status());
        assertEquals("STALE_REVISION", stale.code());
        assertTrue(stale.body().get("detail").asString().contains("Load it again"));
        assertEquals("STALE_REVISION", asha.change("DELETE", path, null, revision).code());
    }

    @Test
    void readingAnUnchangedGroupAgainCostsNoBody() {
        Group group = createGroup(75);
        Map<String, String> seen = Map.of("If-None-Match", "\"" + group.revision() + "\"");
        assertEquals(304, group.host().send("GET", group.path(), null, seen).status());
        join(group, personA());
        assertEquals(200, group.host().send("GET", group.path(), null, seen).status());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "name            | \"\"        | must not be blank",
        "name            | \"" + "12345678901234567890123456789012345678901" + "\" | size must be between 0 and 40",
        "name            | \"a\\u0000b\" | must not contain control characters",
        "originStationId | \"NOWHERE\" | is not a station in the timetable",
        "homeStationId   | \"NOWHERE\" | is not a station in the timetable",
        "maxChanges      | 4           | must be less than or equal to 3",
        "maxChanges      | -1          | must be greater than or equal to 0",
        "homeBy          | \"17:00\"   | must be later than availableFrom",
        "homeBy          | \"18:00\"   | must be later than availableFrom",
        "availableFrom   | null        | must not be null",
        "homeByNextDay   | null        | must not be null"})
    void explainsWhichValueIsWrong(String field, String value, String message) {
        Group group = createGroup(75);
        String body = "{\"member\":" + json(personA(), field, value) + "}";
        Reply reply = group.host().post(group.path() + "/members", body);

        assertEquals(400, reply.status(), reply.response().body());
        assertEquals("INVALID_REQUEST", reply.code());
        JsonNode problem = reply.body().get("fields").get(0);
        assertTrue(problem.get("field").asString().endsWith(field), problem.toString());
        assertTrue(problem.get("message").asString().contains(message), problem.toString());
        assertEquals(reply.response().headers().firstValue("X-Request-Id").orElseThrow(), reply.body().get("requestId").asString());
    }

    @Test
    void aNextDayDeadlineIsExplicitAndAtMostADayAway() {
        Group group = createGroup(75);
        Map<String, Object> overnight = with(with(personA(), "homeBy", "01:30"), "homeByNextDay", true);
        JsonNode member = group.host().post(group.path() + "/members", Map.of("member", overnight)).body().get("members").get(0);
        assertEquals("01:30", member.get("homeBy").asString());
        assertTrue(member.get("homeByNextDay").asBoolean());

        String path = memberPath(group, group.host());
        Map<String, Object> wholeDay = with(with(personA(), "homeBy", "18:00"), "homeByNextDay", true);
        assertEquals(200, group.host().change("PUT", path, wholeDay, group.revision()).status());
        Map<String, Object> longer = with(wholeDay, "homeBy", "18:01");
        assertTrue(group.host().change("PUT", path, longer, group.revision()).body().get("fields").get(0)
                .get("message").asString().contains("within 24 hours"));
    }

    @ParameterizedTest
    @CsvSource({"minimumMinutes, 0", "minimumMinutes, 721", "bufferMinutes, 11", "bufferMinutes, -1",
        "travelDate, 2026-12-31", "travelDate, 2028-01-01"})
    void rejectsSettingsOutsideTheLimits(String field, String value) {
        Reply reply = browser().post("/api/groups", with(settings("2027-01-15", 75, 2), field, value));
        assertEquals(400, reply.status(), reply.response().body());
        assertEquals(field, reply.body().get("fields").get(0).get("field").asString());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "{", "[]", "{\"travelDate\":\"soon\",\"minimumMinutes\":75}",
        "{\"travelDate\":\"2027-01-15\",\"minimumMinutes\":75,\"admin\":true}"})
    void rejectsBodiesThatAreNotTheDocumentedJson(String body) {
        Reply reply = browser().post("/api/groups", body);
        assertEquals(400, reply.status());
        assertEquals("MALFORMED_REQUEST", reply.code());
        assertFalse(reply.response().body().contains("jackson"), reply.response().body());
    }

    @Test
    void unknownAddressesAndMethodsHaveTheSameKindOfAnswer() {
        Group group = createGroup(75);
        assertEquals("BAD_REQUEST", group.host().get("/api/groups/not-an-id").code().replace("NO_ACCESS", "BAD_REQUEST"));
        assertEquals("METHOD_NOT_ALLOWED", group.host().change("DELETE", group.path(), null, 1).code());
        for (String path : List.of("/api/unknown", "/", "/actuator/health", "/actuator/timetable")) {
            assertTrue(browser().get(path).status() >= 400, path);
        }
    }

    @Test
    void listsStationsAndDescribesTheTimetable() {
        JsonNode all = browser().get("/api/stations").body();
        assertEquals(6, all.get("matches").asInt());
        assertEquals("East", all.get("stations").get(0).get("name").asString());
        JsonNode found = browser().get("/api/stations?query=%20pAr&limit=1").body();
        assertEquals("PARK", found.get("stations").get(0).get("id").asString());
        assertEquals(1, browser().get("/api/stations?limit=1").body().get("stations").size());
        assertEquals("INVALID_REQUEST", browser().get("/api/stations?limit=501").code());
        assertEquals("limit", browser().get("/api/stations?limit=0").body().get("fields").get(0).get("field").asString());

        JsonNode dataset = browser().get("/api/dataset").body();
        assertTrue(dataset.get("simulation").asBoolean());
        assertEquals("Simulation mode · Sample timetable", dataset.get("label").asString());
        assertEquals("park-lake-8-trips", dataset.get("feedVersion").asString());
        assertEquals(all.get("datasetVersion"), dataset.get("version"));
    }

    static String id(Group group) {
        return group.path().substring(group.path().lastIndexOf('/') + 1);
    }

    private static String json(Map<String, Object> values, String field, String raw) {
        StringBuilder json = new StringBuilder("{\"").append(field).append("\":").append(raw);
        values.forEach((key, value) -> {
            if (!key.equals(field)) {
                json.append(",\"").append(key).append("\":").append(value instanceof String ? "\"" + value + "\"" : value);
            }
        });
        return json.append("}").toString();
    }
}
