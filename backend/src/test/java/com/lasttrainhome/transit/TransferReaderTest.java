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
        TransferRules rules = feed.read().transfers();

        assertEquals(Optional.of(new Walk(180, true)), rules.walk("X", "Y"));
        assertEquals(Optional.of(new Walk(180, true)), rules.walk("X", "X"));
    }

    @Test
    void theAssumedTimeCanBeChanged() throws IOException {
        TransferRules rules = feed.read(simulation(Map.of(), 240)).transfers();

        assertEquals(Optional.of(new Walk(240, true)), rules.walk("X", "Y"));
    }

    @Test
    void scheduledDataNeedsAPublishedOrReviewedTimeEverywhere() throws IOException {
        DatasetSettings noTimes = DatasetSettings.scheduled("Real", "Operator", "Written permission", Map.of());
        ImportException problem = assertThrows(ImportException.class, () -> feed.read(noTimes));
        assertEquals(ImportException.Reason.UNSUPPORTED, problem.reason());
        assertTrue(problem.getMessage().contains("No walking time from"), problem.getMessage());

        DatasetSettings reviewed =
                DatasetSettings.scheduled("Real", "Operator", "Written permission", Map.of("HUB", 90, "OTHER", 60));
        assertEquals(Optional.of(new Walk(90, false)), feed.read(reviewed).transfers().walk("X", "Y"));
    }

    @Test
    void publishedTimesComeBeforeReviewedTimesAndThenAssumedOnes() throws IOException {
        feed.put("transfers.txt", HEADER + "X,Y,2,300\n");
        TransferRules rules = feed.read(simulation(Map.of("HUB", 90), 180)).transfers();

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
        TransferRules rules = feed.read(simulation(Map.of("HUB", 90), 180)).transfers();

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
        "X,Y,2,          | row 2, min_transfer_time: must not be blank",
        "X,Y,2,-5        | row 2, min_transfer_time: must be whole seconds",
        "X,Y,2,1.5       | row 2, min_transfer_time: must be whole seconds",
        "X,Y,9,          | row 2, transfer_type: must be from 0 to 5",
        "X,NOWHERE,2,60  | row 2, to_stop_id: NOWHERE is not a platform",
        ",Y,2,60         | row 2, from_stop_id: must not be blank"})
    void rejectsInvalidRules(String row, String message) {
        feed.put("transfers.txt", HEADER + row + "\n");
        feed.assertInvalid("transfers.txt, " + message);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "X,Y,1,          | row 2, transfer_type: 1 is not supported",
        "X,Y,4,          | row 2, transfer_type: 4 is not supported",
        "X,OTHER,2,60    | row 2, to_stop_id: OTHER is at a different station",
        "HUB,X,2,60      | row 2, to_stop_id: a rule must join two platforms"})
    void rejectsRulesItCannotRepresent(String row, String message) {
        feed.put("transfers.txt", HEADER + row + "\n");
        feed.assertUnsupported("transfers.txt, " + message);
    }

    @ParameterizedTest
    @ValueSource(strings = {"from_route_id", "to_route_id", "from_trip_id", "to_trip_id"})
    void rejectsRulesForParticularRoutesOrTrips(String column) {
        feed.put("transfers.txt", "from_stop_id,to_stop_id,transfer_type,min_transfer_time," + column + "\nX,Y,3,,T1\n");
        feed.assertUnsupported("transfers.txt, row 2, " + column + ": rules for particular routes or trips");
    }

    @Test
    void rejectsTwoRulesForOnePair() {
        feed.put("transfers.txt", HEADER + "X,Y,2,60\nX,Y,3,\n");
        feed.assertInvalid("transfers.txt, row 3, to_stop_id: there is already a rule from X to Y");
    }

    @Test
    void rejectsReviewedTimesForUnknownStationsAndNegativeTimes() {
        assertThrows(ImportException.class,
                () -> feed.read(simulation(Map.of("NOWHERE", 60), 180)));
        assertThrows(IllegalArgumentException.class, () -> simulation(Map.of("HUB", -1), 180));
        assertThrows(IllegalArgumentException.class, () -> simulation(Map.of(), -1));
    }

    private static DatasetSettings simulation(Map<String, Integer> reviewed, int assumed) {
        return new DatasetSettings(DatasetSettings.Mode.SIMULATION, "Test", "Written in a test", "", reviewed, OptionalInt.of(assumed));
    }
}
