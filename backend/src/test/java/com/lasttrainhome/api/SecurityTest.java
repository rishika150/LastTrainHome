package com.lasttrainhome.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lasttrainhome.api.Browser.Reply;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

class SecurityTest extends ApiTest {

    @Test
    void everyChangeNeedsACsrfToken() {
        Group group = createGroup(75);
        Browser host = group.host();
        Map<String, String> revision = Map.of("If-Match", "\"1\"");
        List<Reply> replies = List.of(
                browser().send("POST", "/api/groups", settings("2027-01-15", 75, 2), Map.of()),
                browser().send("POST", group.path() + "/members", joining(group, personA()), Map.of()),
                host.send("PUT", group.path() + "/settings", settings("2027-01-15", 60, 2), revision),
                host.send("POST", group.path() + "/close", null, revision),
                host.send("POST", group.path() + "/recommendations", null, Map.of()),
                host.send("POST", group.path() + "/close", null, Map.of("If-Match", "\"1\"", "X-XSRF-TOKEN", "wrong")));

        for (Reply reply : replies) {
            assertEquals(403, reply.status());
            assertEquals("CSRF_TOKEN_INVALID", reply.code());
        }
        assertEquals(1, group.revision(), "nothing was changed");
    }

    /** The page asks for the timetable and the stations at the same time. Two tokens would compete for one cookie. */
    @Test
    void onlyOneAddressMakesACsrfTokenAndItRepeatsTheOneInUse() {
        for (String path : List.of("/api/dataset", "/api/stations")) {
            assertEquals(List.of(), browser().get(path).response().headers().allValues("Set-Cookie"), path);
        }

        Browser visitor = browser();
        String token = visitor.get("/api/csrf").body().get("token").asString();
        assertEquals(visitor.csrfToken(), token, "the answer and the cookie agree");
        assertEquals(token, visitor.get("/api/csrf").body().get("token").asString(), "asking again changes nothing");
        assertEquals(201, visitor.send("POST", "/api/groups", settings("2027-01-15", 75, 2), Map.of("X-XSRF-TOKEN", token)).status());
    }

    @Test
    void theCredentialCookieIsKeptFromScriptsOtherSitesAndOtherGroups() {
        Browser host = browser();
        Reply created = host.post("/api/groups", settings("2027-01-15", 75, 2));
        String cookie = created.response().headers().allValues("Set-Cookie").stream()
                .filter(value -> value.startsWith("group_access=")).findFirst().orElseThrow();
        String path = "/api/groups/" + created.body().get("group").get("id").asString();

        assertTrue(cookie.contains("; HttpOnly"), "scripts cannot read it");
        assertTrue(cookie.contains("; SameSite=Strict"), "other sites cannot use it");
        assertTrue(cookie.contains("Path=" + path + ";"), "other groups do not receive it");
        assertTrue(cookie.contains("Max-Age=172800"), "it ends with the group");
        assertFalse(created.response().body().contains(host.credential()), "it is not in the body");
        assertTrue(created.response().headers().allValues("Set-Cookie").stream().noneMatch(value -> value.contains("JSESSIONID")));
    }

    @Test
    void onePersonCanBelongToSeveralGroups() {
        Browser person = browser();
        String first = "/api/groups/" + person.post("/api/groups", settings("2027-01-15", 75, 2)).body().get("group").get("id").asString();
        String second = "/api/groups/" + person.post("/api/groups", settings("2027-01-15", 60, 2)).body().get("group").get("id").asString();

        assertEquals(75, person.get(first).body().get("minimumMinutes").asInt());
        assertEquals(60, person.get(second).body().get("minimumMinutes").asInt());
    }

    @Test
    void largeBodiesAreRefusedEvenWithoutAStatedSize() throws Exception {
        String large = "{\"travelDate\":\"" + "x".repeat(20_000) + "\"}";
        Reply reply = browser().post("/api/groups", large);
        assertEquals(413, reply.status());
        assertEquals("BODY_TOO_LARGE", reply.code());

        Browser browser = browser();
        String token = browser.csrfToken();
        HttpRequest chunked = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/groups"))
                .POST(HttpRequest.BodyPublishers.ofInputStream(() -> new ByteArrayInputStream(large.getBytes())))
                .header("Content-Type", "application/json").header("X-XSRF-TOKEN", token).build();
        HttpClient client = HttpClient.newBuilder().cookieHandler(browser.cookies()).build();
        assertEquals(413, client.send(chunked, HttpResponse.BodyHandlers.ofString()).statusCode());
    }

    @Test
    void otherOriginsMayNotReadAnything() throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/dataset"))
                .header("X-Test", "x").build();
        HttpResponse<String> reply = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
        assertTrue(reply.headers().firstValue("Access-Control-Allow-Origin").isEmpty());
        assertEquals("nosniff", reply.headers().firstValue("X-Content-Type-Options").orElseThrow());
        assertEquals("DENY", reply.headers().firstValue("X-Frame-Options").orElseThrow());
        assertTrue(reply.headers().firstValue("Cache-Control").orElseThrow().contains("no-store"));
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void logsHaveNoSecretsNamesOrAddressesOfGroups(CapturedOutput output) {
        Group group = createGroup(75);
        Browser asha = join(group, with(personA(), "name", "Nameless-Secret-Person"));
        join(group, personB());
        asha.post(group.path() + "/recommendations", null);
        browser().post(group.path() + "/members", joining(group, with(personA(), "name", "Nameless-Secret-Person")));
        asha.change("PUT", memberPath(group, asha), "{\"name\":\"Nameless-Secret-Person\",", group.revision());

        String logs = output.getAll();
        assertTrue(logs.contains("/api/groups/{groupId}/recommendations"), "requests are logged by their pattern");
        assertTrue(logs.contains("Planned a meeting"));
        for (String secret : List.of("Nameless-Secret-Person", group.invitation(), asha.credential(),
                group.host().credential(), GroupApiTest.id(group))) {
            assertFalse(logs.contains(secret), secret);
        }
    }
}
