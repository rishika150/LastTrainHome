package com.lasttrainhome.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lasttrainhome.api.Browser.Reply;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

/** Runs with small limits, so that they are reached. */
@TestPropertySource(properties = {"web.create-limit=2", "web.join-limit=3", "web.plan-limit=2"})
class RateLimitTest extends ApiTest {

    @Test
    void limitsCreatingJoiningAndPlanningSeparately() {
        Group group = createGroup(75);
        assertEquals(400, browser().post("/api/groups", Map.of()).status(), "invalid requests count too");
        Reply refused = browser().post("/api/groups", settings("2027-01-15", 75, 2));
        assertEquals(429, refused.status());
        assertEquals("TOO_MANY_REQUESTS", refused.code());
        int wait = Integer.parseInt(refused.response().headers().firstValue("Retry-After").orElseThrow());
        assertTrue(wait > 0 && wait <= 60, "wait " + wait);

        Browser asha = join(group, personA());
        Browser bilal = join(group, personB());
        browser().post(group.path() + "/invitation/preview", Map.of("invitation", "guess"));
        assertEquals(429, browser().post(group.path() + "/invitation/preview", Map.of("invitation", "guess")).status());

        String plan = group.path() + "/recommendations";
        assertEquals(200, asha.post(plan, null).status());
        assertEquals(200, asha.post(plan, null).status());
        assertEquals(429, asha.post(plan, null).status());
        assertEquals(200, bilal.post(plan, null).status(), "each person has their own limit");
        assertEquals(200, asha.get(group.path()).status(), "reading is not limited");

        clock.move(Duration.ofMinutes(1));
        assertEquals(200, asha.post(plan, null).status());
        createGroup(75);
    }

    @Test
    void inventedCredentialsDoNotEscapeTheLimit() {
        // Counts are kept between tests, so this one needs a time that no other test has used.
        clock.move(Duration.ofHours(1));
        String plan = "/api/groups/" + UUID.randomUUID() + "/recommendations";
        for (int request = 0; request < 20; request++) {
            assertEquals(401, planWith("%043d".formatted(request), plan).status());
        }
        assertEquals(429, planWith("%043d".formatted(20), plan).status());
    }

    private Reply planWith(String credential, String path) {
        Browser browser = browser();
        String token = browser.get("/api/csrf").response().headers().allValues("Set-Cookie").getFirst().split("[=;]")[1];
        return browser.send("POST", path, null,
                Map.of("Cookie", "XSRF-TOKEN=" + token + "; group_access=" + credential, "X-XSRF-TOKEN", token));
    }
}
