package com.lasttrainhome.transit;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.function.UnaryOperator;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** A small valid feed that a test can change before reading it. */
final class TestFeed {

    private final Path zipFile;
    private final Map<String, String> files = new HashMap<>();

    TestFeed(Path folder) {
        zipFile = folder.resolve("feed.zip");
        files.put("agency.txt", "agency_name,agency_timezone\nMetro,Asia/Kolkata\n");
        files.put("calendar.txt", """
                service_id,monday,tuesday,wednesday,thursday,friday,saturday,sunday,start_date,end_date
                DAILY,1,1,1,1,1,1,1,20270101,20271231
                """);
        files.put("stops.txt", "stop_id,stop_name\nX,\"Old Town, North\"\nY,Harbour\n");
        files.put("trips.txt", "route_id,service_id,trip_id\nR,DAILY,T1\n");
        files.put("stop_times.txt", """
                trip_id,arrival_time,departure_time,stop_id,stop_sequence
                T1,25:10:00,25:10:00,Y,20
                T1,23:50:00,23:51:00,X,3
                """);
    }

    void put(String fileName, String content) {
        files.put(fileName, content);
    }

    void remove(String fileName) {
        files.remove(fileName);
    }

    void append(String fileName, String line) {
        files.merge(fileName, line + "\n", String::concat);
    }

    void replace(String fileName, String target, String replacement) {
        assertTrue(files.get(fileName).contains(target), "The feed does not contain " + target);
        files.computeIfPresent(fileName, (name, content) -> content.replace(target, replacement));
    }

    void changeEveryFile(UnaryOperator<String> change) {
        files.replaceAll((name, content) -> change.apply(content));
    }

    Timetable read() throws IOException {
        return read(WalkingDefaults.simulation());
    }

    Timetable read(WalkingDefaults defaults) throws IOException {
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(zipFile))) {
            for (Map.Entry<String, String> file : files.entrySet()) {
                zip.putNextEntry(new ZipEntry(file.getKey()));
                zip.write(file.getValue().getBytes(StandardCharsets.UTF_8));
            }
        }
        return new GtfsReader(defaults).read(zipFile);
    }

    void assertRejected(String expectedMessage) {
        String message = assertThrows(IllegalArgumentException.class, () -> read()).getMessage();
        assertTrue(message.contains(expectedMessage), message);
    }
}
