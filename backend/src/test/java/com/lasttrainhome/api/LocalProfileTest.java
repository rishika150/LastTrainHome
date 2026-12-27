package com.lasttrainhome.api;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

/** Starts with the settings that developers use, apart from the ports and the database. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "management.server.port=0")
@Import(ApiTest.Setup.class)
@ActiveProfiles("local")
class LocalProfileTest {

    @LocalServerPort
    private int port;

    @Test
    void startsWithTheSampleTimetable() {
        assertEquals(200, new Browser(port).get("/readyz").status());
        assertEquals("park-lake-8-trips", new Browser(port).get("/api/dataset").body().get("feedVersion").asString());
        assertEquals(302, new Browser(port).get("/swagger-ui.html").status());
    }
}
