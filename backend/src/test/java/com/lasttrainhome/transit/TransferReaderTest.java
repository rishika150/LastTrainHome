package com.lasttrainhome.transit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lasttrainhome.transit.TransferRules.Walk;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class TransferReaderTest {

    private static final String HEADER = "from_stop_id,to_stop_id,transfer_type,min_transfer_time\n";

    private TestFeed feed;

    /** Trains call at platforms X and Y of station HUB. OTHER is a separate station. */
    @BeforeEach
    void startWithAStationOfTwoPlatforms(@TempDir Path folder) {
        feed = new TestFeed(folder);
        feed.put("stops.txt", """
                stop_id,stop_name,location_type,parent_station
                HUB,Central,1,
                X,Platform 1,0,HUB
                Y,Platform 2,0,HUB
                OTHER,Harbour,0,
                """);
    }

    @Test
    void aSimulationAssumesThreeMinutesAndSaysSo() throws IOException {
        TransferRules rules = feed.read(WalkingDefaults.simulation()).transfers();

        assertEquals(Optional.of(new Walk(180, true)), rules.walk("X", "Y"));
        assertEquals(Optional.of(new Walk(180, true)), rules.walk("X", "X"));
    }

    @Test
    void theAssumedTimeCanBeChanged() throws IOException {
        TransferRules rules = feed.read(new WalkingDefaults(Map.of(), OptionalInt.of(240))).transfers();

        assertEquals(Optional.of(new Walk(240, true)), rules.walk("X", "Y"));
    }

    @Test
    void outsideASimulationAMissingTimeIsAnError() {
        String message = assertThrows(IllegalArgumentException.class, () -> feed.read(WalkingDefaults.none())).getMessage();
        assertTrue(message.contains("No walking time from"), message);
    }

    @Test
    void publishedTimesComeBeforeReviewedTimesAndThenAssumedOnes() throws IOException {
        feed.put("transfers.txt", HEADER + "X,Y,2,300\n");
        TransferRules rules = feed.read(new WalkingDefaults(Map.of("HUB", 90), OptionalInt.of(180))).transfers();

        assertEquals(Optional.of(new Walk(300, false)), rules.walk("X", "Y"), "published");
        assertEquals(Optional.of(new Walk(90, false)), rules.walk("Y", "X"), "reviewed, as the published rule is one way");
        assertEquals(Optional.of(new Walk(180, true)), rules.walk("OTHER", "OTHER"), "assumed");
    }

    @Test
    void aPlatformRuleOverridesTheRuleForItsStation() throws IOException {
        feed.put("transfers.txt", HEADER + "HUB,HUB,2,120\nX,Y,2,300\nY,X,3,\n");
        TransferRules rules = feed.read().transfers();

        assertEquals(Optional.of(new Walk(120, false)), rules.walk("X", "X"));
        assertEquals(Optional.of(new Walk(300, false)), rules.walk("X", "Y"));
        assertEquals(Optional.empty(), rules.walk("Y", "X"));
    }

    @Test
    void aBanOnAStationCoversAllItsPlatforms() throws IOException {
        feed.put("transfers.txt", HEADER + "HUB,HUB,3,\n");
        TransferRules rules = feed.read(new WalkingDefaults(Map.of("HUB", 90), OptionalInt.of(180))).transfers();

        assertEquals(Optional.empty(), rules.walk("X", "Y"));
        assertEquals(Optional.empty(), rules.walk("X", "X"));
    }

    @Test
    void aRecommendedTransferDoesNotSupplyATime() throws IOException {
        feed.put("transfers.txt", HEADER + "X,Y,0,60\nY,X,,\n");
        TransferRules rules = feed.read().transfers();

        assertEquals(Optional.of(new Walk(180, true)), rules.walk("X", "Y"));
        assertEquals(Optional.of(new Walk(180, true)), rules.walk("Y", "X"));
    }

    @Test
    void platformsOfDifferentStationsAreNotConnected() throws IOException {
        assertEquals(Optional.empty(), feed.read().transfers().walk("X", "OTHER"));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "X,Y,1,          | transfer_type 1 is not supported",
        "X,Y,4,          | transfer_type 4 is not supported",
        "X,Y,2,          | min_transfer_time must be whole seconds",
        "X,Y,2,-5        | min_transfer_time must be whole seconds",
        "X,Y,2,1.5       | min_transfer_time must be whole seconds",
        "X,OTHER,2,60    | Transfers between stations are not supported",
        "HUB,X,2,60      | must join two platforms or name the station twice",
        "X,NOWHERE,2,60  | Unknown stop or station NOWHERE",
        ",Y,2,60         | Blank from_stop_id"})
    void rejectsRulesItCannotRepresent(String row, String message) {
        feed.put("transfers.txt", HEADER + row + "\n");
        feed.assertRejected(message);
    }

    @ParameterizedTest
    @ValueSource(strings = {"from_route_id", "to_route_id", "from_trip_id", "to_trip_id"})
    void rejectsRulesForParticularRoutesOrTrips(String column) {
        feed.put("transfers.txt", "from_stop_id,to_stop_id,transfer_type,min_transfer_time," + column + "\nX,Y,3,,T1\n");
        feed.assertRejected("particular routes or trips are not supported: " + column + " T1");
    }

    @Test
    void rejectsTwoRulesForOnePair() {
        feed.put("transfers.txt", HEADER + "X,Y,2,60\nX,Y,3,\n");
        feed.assertRejected("Two transfer rules from X to Y");
    }

    @Test
    void rejectsReviewedTimesForUnknownStationsAndNegativeTimes() {
        assertThrows(IllegalArgumentException.class,
                () -> feed.read(new WalkingDefaults(Map.of("NOWHERE", 60), OptionalInt.of(180))));
        assertThrows(IllegalArgumentException.class, () -> new WalkingDefaults(Map.of("HUB", -1), OptionalInt.empty()));
        assertThrows(IllegalArgumentException.class, () -> new WalkingDefaults(Map.of(), OptionalInt.of(-1)));
    }
}
