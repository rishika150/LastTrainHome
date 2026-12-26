package com.lasttrainhome.transit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class GtfsReaderTest {

    @TempDir
    Path folder;

    private final Map<String, String> files = new HashMap<>();

    @BeforeEach
    void startWithAValidFeed() {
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

    @Test
    void readsStationsAndPutsStopsInSequenceOrder() throws IOException {
        Timetable timetable = read();

        assertEquals(List.of(new Station("X", "Old Town, North"), new Station("Y", "Harbour")), timetable.stations());
        assertEquals(List.of(new Trip("T1", List.of(
                new StopTime("X", 85_800, 85_860),
                new StopTime("Y", 90_600, 90_600)))), timetable.trips());
    }

    @Test
    void rejectsAMissingFile() {
        files.remove("stops.txt");
        assertRejected("Missing stops.txt");
    }

    @Test
    void rejectsAStopThatDoesNotExist() {
        replace("stop_times.txt", ",Y,", ",Z,");
        assertRejected("Unknown trip or stop");
    }

    @Test
    void rejectsATripThatDoesNotExist() {
        replace("trips.txt", "T1", "T2");
        assertRejected("Unknown trip or stop");
    }

    @Test
    void rejectsATripThatGoesBackInTime() {
        replace("stop_times.txt", "25:10:00,25:10:00", "23:40:00,23:40:00");
        assertRejected("goes back in time");
    }

    @Test
    void rejectsATripWithOneStop() {
        replace("stop_times.txt", "T1,25:10:00,25:10:00,Y,20\n", "");
        assertRejected("at least two stops");
    }

    @Test
    void rejectsRepeatedIdentifiers() {
        replace("stop_times.txt", ",20\n", ",3\n");
        assertRejected("Repeated stop_sequence");
        files.merge("trips.txt", "R,DAILY,T1\n", String::concat);
        assertRejected("Repeated trip_id");
        files.merge("stops.txt", "X,Again\n", String::concat);
        assertRejected("Repeated stop_id");
        files.merge("calendar.txt", "DAILY,1,1,1,1,1,1,1,20280101,20281231\n", String::concat);
        assertRejected("Repeated service_id");
    }

    @Test
    void rejectsFeedsWithSeveralServices() {
        files.merge("calendar.txt", "NEXT_YEAR,1,1,1,1,1,1,1,20280101,20281231\n", String::concat);
        files.merge("trips.txt", "R,NEXT_YEAR,T2\n", String::concat);
        assertRejected("Only one service_id");
    }

    @Test
    void rejectsATripWhoseServiceDoesNotExist() {
        replace("trips.txt", "DAILY", "GHOST");
        assertRejected("Unknown service_id GHOST");
    }

    @Test
    void rejectsAServiceThatDoesNotRunEveryDay() {
        replace("calendar.txt", "DAILY,1,1,1,1,1,1,1", "DAILY,1,1,1,1,1,1,0");
        assertRejected("does not run every day");
    }

    @Test
    void rejectsAFeedWithoutACalendar() {
        files.remove("calendar.txt");
        assertRejected("Missing calendar.txt");
    }

    @ParameterizedTest
    @ValueSource(strings = {"America/New_York", ""})
    void rejectsAnyOtherAgencyTimezone(String timezone) {
        replace("agency.txt", "Asia/Kolkata", timezone);
        assertRejected("agency_timezone must be Asia/Kolkata");
    }

    @Test
    void readsFilesThatStartWithAByteOrderMark() throws IOException {
        Timetable plain = read();
        files.replaceAll((name, content) -> "\uFEFF" + content);

        assertEquals(plain, read());
    }

    @Test
    void rejectsFilesItWouldOtherwiseIgnore() {
        files.put("transfers.txt", "from_stop_id,to_stop_id,transfer_type\n");
        assertRejected("transfers.txt is not supported");
    }

    @ParameterizedTest
    @ValueSource(strings = {"pickup_type", "drop_off_type"})
    void rejectsStopsWithBoardingRestrictions(String column) {
        replace("stop_times.txt", "stop_sequence\n", "stop_sequence," + column + "\n");
        replace("stop_times.txt", ",X,3\n", ",X,3,1\n");
        assertRejected(column + " 1 is not supported");
    }

    @Test
    void rejectsPlatformsAndParentStations() {
        files.put("stops.txt", "stop_id,stop_name,parent_station\nX,Old Town,\nY,Harbour platform,X\n");
        assertRejected("parent_station X is not supported");
        files.put("stops.txt", "stop_id,stop_name,location_type\nX,Old Town,0\nY,Harbour,1\n");
        assertRejected("location_type 1 is not supported");
    }

    @Test
    void acceptsOptionalColumnsThatHoldTheirDefaults() throws IOException {
        Timetable withoutColumns = read();
        files.put("stops.txt", """
                stop_id,stop_name,location_type,parent_station
                X,"Old Town, North",0,
                Y,Harbour,,
                """);
        files.put("stop_times.txt", """
                trip_id,arrival_time,departure_time,stop_id,stop_sequence,pickup_type,drop_off_type
                T1,23:50:00,23:51:00,X,3,0,0
                T1,25:10:00,25:10:00,Y,20,,
                """);

        assertEquals(withoutColumns, read());
    }

    @Test
    void rejectsBlankIdentifiers() {
        replace("trips.txt", "R,DAILY,T1", "R,DAILY,");
        assertRejected("Blank trip_id");
        replace("trips.txt", "R,DAILY,", "R,,T1");
        assertRejected("Blank service_id");
        files.merge("stops.txt", " ,Nameless\n", String::concat);
        assertRejected("Blank stop_id");
    }

    private void replace(String fileName, String target, String replacement) {
        files.computeIfPresent(fileName, (name, content) -> content.replace(target, replacement));
    }

    private void assertRejected(String expectedMessage) {
        String message = assertThrows(IllegalArgumentException.class, this::read).getMessage();
        assertTrue(message.contains(expectedMessage), message);
    }

    private Timetable read() throws IOException {
        Path zipFile = folder.resolve("feed.zip");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(zipFile))) {
            for (Map.Entry<String, String> file : files.entrySet()) {
                zip.putNextEntry(new ZipEntry(file.getKey()));
                zip.write(file.getValue().getBytes(StandardCharsets.UTF_8));
            }
        }
        return new GtfsReader().read(zipFile);
    }
}
