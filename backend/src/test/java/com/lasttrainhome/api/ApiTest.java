package com.lasttrainhome.api;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.lasttrainhome.api.Browser.Reply;
import com.lasttrainhome.timetable.Timetables;
import com.zaxxer.hikari.HikariDataSource;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** Runs the whole application against a real PostgreSQL, with the sample timetable and a clock that tests can move. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "management.server.port=0", "web.frontend-url=http://localhost:5173", "web.secure-cookies=false",
    "web.create-limit=10000", "web.join-limit=10000", "web.plan-limit=10000", "groups.cleanup-interval=PT24H",
    "timetable.mode=SIMULATION", "timetable.label=Simulation mode · Sample timetable", "timetable.source=Test",
    "timetable.assumed-walking-seconds=180"})
@Import(ApiTest.Setup.class)
abstract class ApiTest {

    static final Path EIGHT_TRIPS = Path.of("..", "fixtures", "park-lake.zip");
    static final Path NINE_TRIPS = Path.of("..", "fixtures", "park-lake-ninth-trip.zip");
    static final Path TIMETABLE = temporaryFile();

    @TestConfiguration(proxyBeanMethods = false)
    static class Setup {

        @Bean
        @ServiceConnection
        PostgreSQLContainer database() {
            return new PostgreSQLContainer("postgres:17-alpine");
        }

        @Bean
        @Primary
        MovableClock movableClock() {
            return new MovableClock();
        }
    }

    /** Runs with the real time, moved forward by as much as a test asks for. */
    static final class MovableClock extends Clock {

        private volatile Duration moved = Duration.ZERO;

        void move(Duration duration) {
            moved = moved.plus(duration);
        }

        void reset() {
            moved = Duration.ZERO;
        }

        @Override
        public Instant instant() {
            return Instant.now().plus(moved);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }

    @DynamicPropertySource
    static void timetable(DynamicPropertyRegistry registry) {
        registry.add("timetable.file", TIMETABLE::toString);
    }

    @LocalServerPort
    int port;
    @Autowired
    MovableClock clock;
    @Autowired
    JdbcTemplate sql;
    @Autowired
    HikariDataSource dataSource;
    /** The real component, which a test can also pause. */
    @MockitoSpyBean
    Timetables timetables;

    @BeforeEach
    void startWithTheSampleTimetable() {
        clock.reset();
        useTimetable(EIGHT_TRIPS);
    }

    void useTimetable(Path file) {
        try {
            Files.copy(file, TIMETABLE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException problem) {
            throw new IllegalStateException(problem);
        }
        timetables.refresh();
    }

    Browser browser() {
        return new Browser(port);
    }

    /** A group whose host has not joined, together with the host's browser and the invitation. */
    record Group(String path, String invitation, Browser host) {

        long revision() {
            return host.get(path).revision();
        }
    }

    Group createGroup(int minimumMinutes) {
        Browser host = browser();
        Reply reply = host.post("/api/groups", settings("2027-01-15", minimumMinutes, 2));
        assertEquals(201, reply.status(), reply.response().body());
        String link = reply.body().get("invitationUrl").asString();
        return new Group("/api/groups/" + reply.body().get("group").get("id").asString(),
                link.substring(link.lastIndexOf('.') + 1), host);
    }

    Browser join(Group group, Map<String, Object> member) {
        Browser browser = browser();
        Reply reply = browser.post(group.path() + "/members", joining(group, member));
        assertEquals(201, reply.status(), reply.response().body());
        return browser;
    }

    static String memberPath(Group group, Browser member) {
        return group.path() + "/members/" + member.get(group.path()).body().get("you").get("memberId").asString();
    }

    static Map<String, Object> joining(Group group, Map<String, Object> member) {
        return Map.of("invitation", group.invitation(), "member", member);
    }

    static Map<String, Object> settings(String date, int minimumMinutes, int bufferMinutes) {
        return Map.of("travelDate", date, "minimumMinutes", minimumMinutes, "bufferMinutes", bufferMinutes);
    }

    /** The two people of the sample timetable. */
    static Map<String, Object> personA() {
        return member("Asha", "WEST", "NORTH", "18:00", "20:45");
    }

    static Map<String, Object> personB() {
        return member("Bilal", "EAST", "SOUTH", "18:10", "21:00");
    }

    static Map<String, Object> member(String name, String origin, String home, String from, String homeBy) {
        return Map.of("name", name, "originStationId", origin, "homeStationId", home, "availableFrom", from,
                "homeBy", homeBy, "homeByNextDay", false, "maxChanges", 0);
    }

    static Map<String, Object> with(Map<String, Object> values, String key, Object value) {
        Map<String, Object> changed = new HashMap<>(values);
        if (value == null) {
            changed.remove(key);
        } else {
            changed.put(key, value);
        }
        return changed;
    }

    private static Path temporaryFile() {
        try {
            Path file = Files.createTempFile("test-timetable-", ".zip");
            Files.copy(EIGHT_TRIPS, file, StandardCopyOption.REPLACE_EXISTING);
            file.toFile().deleteOnExit();
            return file;
        } catch (IOException problem) {
            throw new IllegalStateException(problem);
        }
    }
}
