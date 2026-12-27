package com.lasttrainhome.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lasttrainhome.api.Browser.Reply;
import java.time.Duration;
import java.util.Map;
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
}
