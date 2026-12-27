package com.lasttrainhome.transit;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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
        assertEquals(List.of(new Trip("T1", new Route("R", "R", Optional.empty()), "DAILY", List.of(
                new StopTime("X", "X", 85_800, 85_860, true, true),
                new StopTime("Y", "Y", 90_600, 90_600, true, true)))), timetable.trips());
    }

    @ParameterizedTest
    @ValueSource(strings = {"agency.txt", "routes.txt", "stops.txt", "trips.txt", "stop_times.txt"})
    void rejectsAMissingFile(String fileName) {
        feed.remove(fileName);
        feed.assertInvalid(fileName + " is missing");
    }

    @ParameterizedTest
    @CsvSource({"agency.txt, agency_timezone", "routes.txt, route_type", "stops.txt, stop_name", "trips.txt, service_id",
        "stop_times.txt, stop_sequence", "calendar.txt, sunday"})
    void rejectsAMissingColumn(String fileName, String column) {
        feed.replace(fileName, column, "other");
        feed.assertInvalid(fileName + " is missing the column " + column);
    }

    /** Each line gives a file, the text to replace, its replacement and the expected message. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "stops.txt      | Y,Harbour     | ,Harbour       | row 3, stop_id: must not be blank",
        "stops.txt      | Y,Harbour     | X,Harbour      | row 3, stop_id: X is repeated",
        "stops.txt      | Y,Harbour     | Y,             | row 3, stop_name: must not be blank",
        "stops.txt      | Y,Harbour     | Y,Harbour,Pier | row 3, whole row: has more values",
        "routes.txt     | R,1           | ,1             | row 2, route_id: must not be blank",
        "routes.txt     | R,1           | Q,1            | trips.txt, row 2, route_id: R is not in routes.txt",
        "trips.txt      | R,DAILY,T1    | R,GHOST,T1     | row 2, service_id: GHOST is not in the calendar",
        "trips.txt      | R,DAILY,T1    | R,DAILY,       | row 2, trip_id: must not be blank",
        "trips.txt      | R,DAILY,T1    | R,DAILY,T2     | stop_times.txt, row 2, trip_id: T1 is not in trips.txt",
        "stop_times.txt | ,X,3          | ,Z,3           | row 3, stop_id: Z is not in stops.txt",
        "stop_times.txt | ,X,3          | ,X,20          | row 3, stop_sequence: 20 is repeated in trip T1",
        "stop_times.txt | ,X,3          | ,X,-3          | row 3, stop_sequence: must be a whole number",
        "stop_times.txt | ,X,3          | ,X,first       | row 3, stop_sequence: must be a whole number",
        "stop_times.txt | 23:50:00      | 23:70:00       | row 3, arrival_time: Expected a time",
        "stop_times.txt | 25:10:00,25   | 23:40:00,23    | trip T1, stop_sequence 20: goes back in time",
        "stop_times.txt | 23:50:00      | 23:52:00       | trip T1, stop_sequence 3: goes back in time"})
    void rejectsInvalidData(String fileName, String target, String replacement, String message) {
        feed.replace(fileName, target, replacement == null ? "" : replacement);
        feed.assertInvalid(message);
    }

    @Test
    void rejectsTripsWithoutEnoughStops() {
        feed.replace("stop_times.txt", "T1,25:10:00,25:10:00,Y,20\n", "");
        feed.assertInvalid("stop_times.txt, trip T1: needs at least two stops");
        feed.append("trips.txt", "R,DAILY,T1");
        feed.assertInvalid("trips.txt, row 3, trip_id: T1 is repeated");
        feed.put("trips.txt", "route_id,service_id,trip_id\n");
        feed.assertInvalid("trips.txt has no trips");
    }

    @Test
    void checksAgenciesOfRoutes() throws IOException {
        feed.put("routes.txt", "route_id,route_type,agency_id\nR,1,DMRC\n");
        feed.assertInvalid("routes.txt, row 2, agency_id: DMRC is not in agency.txt");
        feed.put("agency.txt", "agency_id,agency_timezone\nDMRC,Asia/Kolkata\nNMRC,Asia/Kolkata\n");
        feed.read();
        feed.put("agency.txt", "agency_id,agency_timezone\nDMRC,Asia/Kolkata\nDMRC,Asia/Kolkata\n");
        feed.assertInvalid("agency.txt, row 3, agency_id: DMRC is repeated");
        feed.put("agency.txt", "agency_id,agency_timezone\nDMRC,Asia/Kolkata\n,Asia/Kolkata\n");
        feed.assertInvalid("agency.txt, row 3, agency_id: must not be blank");
    }

    @Test
    void rejectsFeaturesThatWouldGiveMisleadingJourneys() {
        feed.replace("stop_times.txt", "T1,23:50:00,", "T1,,");
        feed.assertUnsupported("stop_times.txt, row 3, arrival_time: is blank, and every stop needs an exact time");
        feed.put("routes.txt", "route_id,route_type\nR,3\n");
        feed.assertUnsupported("routes.txt, row 2, route_type: must be 1 (metro) but was '3'");
        feed.put("frequencies.txt", "trip_id,start_time,end_time,headway_secs\n");
        feed.assertUnsupported("frequencies.txt is not supported");
    }

    @Test
    void rejectsApproximateTimes() {
        feed.replace("stop_times.txt", "stop_sequence\n", "stop_sequence,timepoint\n");
        feed.replace("stop_times.txt", ",Y,20\n", ",Y,20,0\n");
        feed.assertUnsupported("stop_times.txt, row 2, timepoint: 0 means that the times are approximate");
    }

    @ParameterizedTest
    @ValueSource(strings = {"America/New_York", "UTC"})
    void rejectsAnyOtherAgencyTimezone(String timezone) {
        feed.replace("agency.txt", "Asia/Kolkata", timezone);
        feed.assertUnsupported("agency.txt, row 2, agency_timezone: must be Asia/Kolkata");
    }

    @Test
    void rejectsAFeedWithoutAnAgency() {
        feed.put("agency.txt", "agency_name,agency_timezone\n");
        feed.assertInvalid("agency.txt has no agency");
    }

    @Test
    void readsFilesThatStartWithAByteOrderMark() throws IOException {
        Timetable plain = feed.read();
        feed.changeEveryFile(content -> "\uFEFF" + content);

        assertEquals(plain, feed.read());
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
    @CsvSource({"pickup_type, 2", "pickup_type, 3", "drop_off_type, 2"})
    void rejectsStopsThatNeedArranging(String column, String type) {
        feed.replace("stop_times.txt", "stop_sequence\n", "stop_sequence," + column + "\n");
        feed.replace("stop_times.txt", ",X,3\n", ",X,3," + type + "\n");
        feed.assertUnsupported("stop_times.txt, row 3, " + column + ": " + type + " means that passengers must make an arrangement");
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

        assertEquals(List.of(new Station("HUB", "Central", Map.of("X", "Platform 1")), new Station("Y", "Harbour")), timetable.stations());
        assertEquals("HUB", timetable.trips().getFirst().stopTimes().getFirst().stationId());
        assertEquals("X", timetable.trips().getFirst().stopTimes().getFirst().platformId());
    }

    @Test
    void readsHowLinesAndPlatformsAreShownToPassengers() throws IOException {
        feed.put("routes.txt", "route_id,route_type,route_short_name,route_long_name,route_color\nR,1,1,Harbour Line,c8553d\n");
        feed.put("stops.txt", "stop_id,stop_name,location_type,parent_station,platform_code\n"
                + "HUB,Central,1,,\nX,Central platform 2,0,HUB,2\nY,Harbour,,,\n");
        Timetable timetable = feed.read();
        assertEquals(new Route("R", "Harbour Line", Optional.of("C8553D")), timetable.trips().getFirst().route());
        assertEquals(Map.of("X", "2"), timetable.stations().getFirst().platforms());

        feed.put("routes.txt", "route_id,route_type,route_short_name\nR,1,M1\n");
        assertEquals("M1", feed.read().trips().getFirst().route().name());
        feed.put("routes.txt", "route_id,route_type,route_color\nR,1,red\n");
        feed.assertInvalid("routes.txt, row 2, route_color: must be six hexadecimal digits");
    }

    @Test
    void rejectsUnclearStationStructure() {
        feed.put("stops.txt", "stop_id,stop_name,parent_station\nX,Old Town,\nY,Harbour platform,X\n");
        feed.assertInvalid("stops.txt, row 3, parent_station: X is not a station");
        feed.put("stops.txt", "stop_id,stop_name,location_type,parent_station\nX,A,1,Y\nY,B,1,\n");
        feed.assertInvalid("stops.txt, row 2, parent_station: must be blank because X is a station");
        feed.put("stops.txt", "stop_id,stop_name,location_type\nX,Old Town,0\nY,Entrance,2\n");
        feed.assertUnsupported("stops.txt, row 3, location_type: 2");
        feed.put("stops.txt", "stop_id,stop_name,location_type\nX,Old Town,0\nY,Harbour,1\n");
        feed.assertInvalid("stop_times.txt, row 2, stop_id: Y is not in stops.txt as a place where trains call");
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
}
