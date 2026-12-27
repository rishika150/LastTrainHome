package com.lasttrainhome.transit;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class GtfsReaderTest {

    private TestFeed feed;

    @BeforeEach
    void startWithAValidFeed(@TempDir Path folder) {
        feed = new TestFeed(folder);
    }

    @Test
    void readsStationsAndPutsStopsInSequenceOrder() throws IOException {
        Timetable timetable = feed.read();

        assertEquals(List.of(new Station("X", "Old Town, North"), new Station("Y", "Harbour")), timetable.stations());
        assertEquals(List.of(new Trip("T1", "DAILY", List.of(
                new StopTime("X", "X", 85_800, 85_860, true, true),
                new StopTime("Y", "Y", 90_600, 90_600, true, true)))), timetable.trips());
    }

    @Test
    void rejectsAMissingFile() {
        feed.remove("stops.txt");
        feed.assertRejected("Missing stops.txt");
    }

    @Test
    void rejectsAStopThatDoesNotExist() {
        feed.replace("stop_times.txt", ",Y,", ",Z,");
        feed.assertRejected("Unknown trip or stop");
    }

    @Test
    void rejectsATripThatDoesNotExist() {
        feed.replace("trips.txt", "T1", "T2");
        feed.assertRejected("Unknown trip or stop");
    }

    @Test
    void rejectsATripThatGoesBackInTime() {
        feed.replace("stop_times.txt", "25:10:00,25:10:00", "23:40:00,23:40:00");
        feed.assertRejected("goes back in time");
    }

    @Test
    void rejectsATripWithOneStop() {
        feed.replace("stop_times.txt", "T1,25:10:00,25:10:00,Y,20\n", "");
        feed.assertRejected("at least two stops");
    }

    @Test
    void rejectsRepeatedIdentifiers() {
        feed.replace("stop_times.txt", ",20\n", ",3\n");
        feed.assertRejected("Repeated stop_sequence");
        feed.append("trips.txt", "R,DAILY,T1");
        feed.assertRejected("Repeated trip_id");
        feed.append("stops.txt", "X,Again");
        feed.assertRejected("Repeated stop_id");
    }

    @Test
    void rejectsATripWhoseServiceDoesNotExist() {
        feed.replace("trips.txt", "DAILY", "GHOST");
        feed.assertRejected("Unknown service_id GHOST");
    }

    @ParameterizedTest
    @ValueSource(strings = {"America/New_York", ""})
    void rejectsAnyOtherAgencyTimezone(String timezone) {
        feed.replace("agency.txt", "Asia/Kolkata", timezone);
        feed.assertRejected("agency_timezone must be Asia/Kolkata");
    }

    @Test
    void rejectsAFeedWithoutAnAgency() {
        feed.put("agency.txt", "agency_name,agency_timezone\n");
        feed.assertRejected("agency.txt has no agency");
    }

    @Test
    void readsFilesThatStartWithAByteOrderMark() throws IOException {
        Timetable plain = feed.read();
        feed.changeEveryFile(content -> "\uFEFF" + content);

        assertEquals(plain, feed.read());
    }

    @Test
    void rejectsFilesItWouldOtherwiseIgnore() {
        feed.put("frequencies.txt", "trip_id,start_time,end_time,headway_secs\n");
        feed.assertRejected("frequencies.txt is not supported");
    }

    @Test
    void readsBoardingRestrictions() throws IOException {
        feed.replace("stop_times.txt", "stop_sequence\n", "stop_sequence,pickup_type,drop_off_type\n");
        feed.replace("stop_times.txt", ",X,3\n", ",X,3,1,0\n");
        feed.replace("stop_times.txt", ",Y,20\n", ",Y,20,0,1\n");
        List<StopTime> stops = feed.read().trips().getFirst().stopTimes();

        assertEquals(new StopTime("X", "X", 85_800, 85_860, false, true), stops.getFirst());
        assertEquals(new StopTime("Y", "Y", 90_600, 90_600, true, false), stops.getLast());
    }

    @ParameterizedTest
    @CsvSource({"pickup_type, 2", "pickup_type, 3", "drop_off_type, 2", "drop_off_type, x"})
    void rejectsStopsThatNeedArranging(String column, String type) {
        feed.replace("stop_times.txt", "stop_sequence\n", "stop_sequence," + column + "\n");
        feed.replace("stop_times.txt", ",X,3\n", ",X,3," + type + "\n");
        feed.assertRejected(column + " " + type + " is not supported");
    }

    @Test
    void readsPlatformsOfAStation() throws IOException {
        feed.put("stops.txt", """
                stop_id,stop_name,location_type,parent_station
                X,Platform 1,0,HUB
                Y,Harbour,,
                HUB,Central,1,
                """);
        Timetable timetable = feed.read();

        assertEquals(List.of(new Station("HUB", "Central"), new Station("Y", "Harbour")), timetable.stations());
        assertEquals("HUB", timetable.trips().getFirst().stopTimes().getFirst().stationId());
        assertEquals("X", timetable.trips().getFirst().stopTimes().getFirst().platformId());
    }

    @Test
    void rejectsUnclearStationStructure() {
        feed.put("stops.txt", "stop_id,stop_name,parent_station\nX,Old Town,\nY,Harbour platform,X\n");
        feed.assertRejected("Stop Y has parent_station X, which is not a station");
        feed.put("stops.txt", "stop_id,stop_name,location_type,parent_station\nX,A,1,Y\nY,B,1,\n");
        feed.assertRejected("Station X cannot have a parent_station");
        feed.put("stops.txt", "stop_id,stop_name,location_type\nX,Old Town,0\nY,Entrance,2\n");
        feed.assertRejected("location_type 2 is not supported");
        feed.put("stops.txt", "stop_id,stop_name,location_type\nX,Old Town,0\nY,Harbour,1\n");
        feed.assertRejected("Unknown trip or stop in stop_times.txt: T1, Y");
    }

    @Test
    void acceptsOptionalColumnsThatHoldTheirDefaults() throws IOException {
        Timetable withoutColumns = feed.read();
        feed.put("stops.txt", """
                stop_id,stop_name,location_type,parent_station
                X,"Old Town, North",0,
                Y,Harbour,,
                """);
        feed.put("stop_times.txt", """
                trip_id,arrival_time,departure_time,stop_id,stop_sequence,pickup_type,drop_off_type
                T1,23:50:00,23:51:00,X,3,0,0
                T1,25:10:00,25:10:00,Y,20,,
                """);

        assertEquals(withoutColumns, feed.read());
    }

    @Test
    void rejectsBlankIdentifiers() {
        feed.replace("trips.txt", "R,DAILY,T1", "R,DAILY,");
        feed.assertRejected("Blank trip_id");
        feed.replace("trips.txt", "R,DAILY,", "R,,T1");
        feed.assertRejected("Blank service_id");
        feed.append("stops.txt", " ,Nameless");
        feed.assertRejected("Blank stop_id");
    }
}
