package com.lasttrainhome.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;

import com.lasttrainhome.api.Browser.Reply;
import java.io.IOException;
import java.nio.file.Files;
import java.sql.Connection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;

/** Starts without a timetable, with production cookies, one allowed origin and room for a single plan. */
@TestPropertySource(properties = {
    "spring.datasource.hikari.maximum-pool-size=2", "spring.datasource.hikari.connection-timeout=500",
    "spring.datasource.hikari.data-source-properties.options=-c lock_timeout=300ms",
    "groups.simultaneous-plans=1", "web.secure-cookies=true", "web.allowed-origins=https://trains.example"})
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_EACH_TEST_METHOD)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class UnusualConditionsTest extends ApiTest {

    @LocalManagementPort
    private int managementPort;

    /** The application starts again before each test, and must not find a file then. */
    @BeforeAll
    @AfterEach
    void removeTheTimetable() throws IOException {
        Files.deleteIfExists(TIMETABLE);
    }

    @Override
    @BeforeEach
    void startWithTheSampleTimetable() {
        // Each test decides when there is a timetable.
    }

    @Test
    void startsWithoutATimetableAndRecoversWhenOneIsImported() throws IOException {
        assertEquals(200, browser().get("/livez").status());
        assertEquals(503, browser().get("/readyz").status());
        assertEquals("{\"status\":\"DOWN\"}", browser().get("/readyz").response().body());
        for (Reply reply : List.of(browser().get("/api/dataset"), browser().get("/api/stations"),
                post(browser(), "/api/groups", settings("2027-01-15", 75, 2)))) {
            assertEquals(503, reply.status());
            assertEquals("TIMETABLE_UNAVAILABLE", reply.code());
        }

        Files.copy(EIGHT_TRIPS, TIMETABLE);
        new Browser(managementPort).send("POST", "/actuator/timetable", null, Map.of());
        assertEquals(200, browser().get("/readyz").status());
        assertEquals(201, post(browser(), "/api/groups", settings("2027-01-15", 75, 2)).status());
    }

    @Test
    void anUnexpectedFailureSaysNothingAboutItsCause() {
        doThrow(new IllegalStateException("password=hunter2 at Database.java")).when(timetables).current();
        Reply reply = browser().get("/api/dataset");

        assertEquals(500, reply.status());
        assertEquals("INTERNAL_ERROR", reply.code());
        assertFalse(reply.response().body().contains("hunter2"));
        assertFalse(reply.response().body().contains("Exception"));
        assertEquals(reply.response().headers().firstValue("X-Request-Id").orElseThrow(), reply.body().get("requestId").asString());
    }

    @Test
    void cookiesAreSecureAndOnlyTheAllowedOriginCanReadResponses() {
        useTimetable(EIGHT_TRIPS);
        Reply csrf = browser().get("/api/csrf");
        Reply created = post(browser(), "/api/groups", settings("2027-01-15", 75, 2));
        for (Reply reply : List.of(csrf, created)) {
            String cookie = reply.response().headers().allValues("Set-Cookie").getFirst();
            assertTrue(cookie.contains("; Secure") && cookie.contains("SameSite=Strict"), cookie);
        }

        assertEquals("https://trains.example", browser().send("GET", "/api/dataset", null, Map.of("Origin", "https://trains.example"))
                .response().headers().firstValue("Access-Control-Allow-Origin").orElseThrow());
        assertEquals(403, browser().send("GET", "/api/dataset", null, Map.of("Origin", "https://other.example")).status());
    }

    @Test
    void saysThatItIsUnavailableWhileTheDatabaseDoesNotAnswerAndThenRecovers() throws Exception {
        useTimetable(EIGHT_TRIPS);
        Reply created = post(browser(), "/api/groups", settings("2027-01-15", 75, 2));
        String path = "/api/groups/" + created.body().get("group").get("id").asString();
        String host = cookie(created);

        try (Connection first = dataSource.getConnection(); Connection second = dataSource.getConnection()) {
            Reply noConnection = post(browser(), "/api/groups", settings("2027-01-15", 75, 2));
            assertEquals(503, noConnection.status());
            assertEquals("DATABASE_UNAVAILABLE", noConnection.code());

            second.close();
            first.setAutoCommit(false);
            first.createStatement().execute("select id from meeting_group for update");
            Reply locked = send(browser(), path + "/invitation", null, host);
            assertEquals(503, locked.status(), "nobody waits for a lock without end");
            assertEquals("DATABASE_UNAVAILABLE", locked.code());
            first.rollback();
        }
        assertEquals(200, send(browser(), path + "/invitation", null, host).status());
    }

    @Test
    void refusesMorePlansThanItHasRoomFor() throws Exception {
        useTimetable(EIGHT_TRIPS);
        Reply created = post(browser(), "/api/groups", settings("2027-01-15", 75, 2));
        String path = "/api/groups/" + created.body().get("group").get("id").asString();
        String host = cookie(created);
        for (Map<String, Object> member : List.of(personA(), personB())) {
            String link = created.body().get("invitationUrl").asString();
            Map<String, Object> body = Map.of("invitation", link.substring(link.lastIndexOf('.') + 1), "member", member);
            assertEquals(201, post(browser(), path + "/members", body).status());
        }

        CountDownLatch planning = new CountDownLatch(1);
        CountDownLatch finish = new CountDownLatch(1);
        AtomicBoolean first = new AtomicBoolean(true);
        doAnswer(call -> {
            if (first.compareAndSet(true, false)) {
                planning.countDown();
                assertTrue(finish.await(20, TimeUnit.SECONDS));
            }
            return call.callRealMethod();
        }).when(timetables).active();
        try (ExecutorService threads = Executors.newSingleThreadExecutor()) {
            Future<Reply> running = threads.submit(() -> send(browser(), path + "/recommendations", null, host));
            assertTrue(planning.await(20, TimeUnit.SECONDS));
            Reply refused = send(browser(), path + "/recommendations", null, host);
            assertEquals(503, refused.status());
            assertEquals("PLANNER_BUSY", refused.code());
            finish.countDown();
            assertEquals(200, running.get().status());
        }
        assertEquals(200, send(browser(), path + "/recommendations", null, host).status(), "there is room again");
    }

    /** Java's cookie store rightly refuses to send secure cookies over HTTP, so these tests send them by hand. */
    private static Reply post(Browser browser, String path, Object body) {
        return send(browser, path, body, "");
    }

    private static Reply send(Browser browser, String path, Object body, String credential) {
        String token = cookie(browser.get("/api/csrf"));
        return browser.send("POST", path, body, Map.of(
                "Cookie", token + (credential.isEmpty() ? "" : "; " + credential), "X-XSRF-TOKEN", token.substring(token.indexOf('=') + 1)));
    }

    private static String cookie(Reply reply) {
        String cookie = reply.response().headers().allValues("Set-Cookie").getFirst();
        return cookie.substring(0, cookie.indexOf(';'));
    }
}
