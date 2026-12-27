package com.lasttrainhome.transit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lasttrainhome.transit.DatasetSettings.Mode;
import com.lasttrainhome.transit.ImportException.Reason;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.RecordComponent;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Checks archive safety, the identity of a dataset and the dates it can be relied on for. */
class DatasetTest {

    private static final Instant NOW = Instant.parse("2026-12-27T10:00:00Z");
    private static final String FEED_INFO = "feed_publisher_name,feed_start_date,feed_end_date,feed_version\n";

    private Path folder;
    private TestFeed feed;

    @BeforeEach
    void startWithAValidFeed(@TempDir Path folder) {
        this.folder = folder;
        feed = new TestFeed(folder);
    }

    // ---- Identity ----

    @Test
    void recordsWhereTheDataCameFrom() throws IOException {
        feed.put("feed_info.txt", FEED_INFO + "Metro,20270101,20271231,v7\n");
        DatasetInfo dataset = read(ImportLimits.DEFAULT).dataset();

        assertEquals(TestFeed.SIMULATION, dataset.settings());
        assertEquals(Optional.of("v7"), dataset.feedVersion());
        assertEquals(64, dataset.checksum().length());
        assertEquals(LocalDate.of(2027, 1, 1), dataset.coveredFrom());
        assertEquals(LocalDate.of(2027, 12, 31), dataset.coveredUntil());
        assertEquals(NOW, dataset.importedAt());
        assertEquals(List.of("Where no walking time is published or reviewed, changing trains is assumed to take 180 seconds"),
                dataset.notes());
    }

    @Test
    void theChecksumChangesWithTheContent() throws IOException {
        String before = read(ImportLimits.DEFAULT).dataset().checksum();
        feed.replace("stops.txt", "Harbour", "Harbor");

        assertFalse(before.equals(read(ImportLimits.DEFAULT).dataset().checksum()));
    }

    @Test
    void theVersionDependsOnTheDataAndItsSettingsButNotOnWhenItWasImported() throws IOException {
        Path file = feed.write();
        DatasetInfo dataset = new GtfsReader(TestFeed.SIMULATION).read(file).dataset();
        DatasetInfo later = new GtfsReader(TestFeed.SIMULATION, ImportLimits.DEFAULT, clock()).read(file).dataset();
        assertFalse(dataset.importedAt().equals(later.importedAt()));
        assertEquals(dataset.version(), later.version());

        DatasetSettings longerWalks = DatasetSettings.simulation("Test", "Written in a test", 240);
        assertFalse(dataset.version().equals(new GtfsReader(longerWalks).read(file).dataset().version()));
        feed.replace("stops.txt", "Harbour", "Harbor");
        assertFalse(dataset.version().equals(new GtfsReader(TestFeed.SIMULATION).read(feed.write()).dataset().version()));
    }

    /** Java orders an unmodifiable map differently in each run, so only a fixed value can show that it is ignored. */
    @Test
    void theVersionIsTheSameInEveryRun() {
        Map<String, Integer> times = new HashMap<>();
        for (int i = 0; i < 20; i++) {
            times.put("S" + i, i);
        }
        DatasetInfo dataset = new DatasetInfo(DatasetSettings.scheduled("Real", "Operator", "Permission", times),
                Optional.empty(), "checksum", LocalDate.EPOCH, LocalDate.EPOCH, NOW, List.of());

        assertEquals("c8fd0db989783c19", dataset.version());
    }

    /** Every list, set and map inside a snapshot must refuse changes, however deeply it is nested. */
    @Test
    void nothingInsideASnapshotCanBeChanged() throws IOException {
        feed.put("calendar_dates.txt", "service_id,date,exception_type\nDAILY,20270116,2\nDAILY,20280101,1\n");
        List<Object> collections = new ArrayList<>();
        collect(new GtfsReader(TestFeed.SIMULATION).read(feed.write()), collections);

        assertTrue(collections.size() > 10, "found only " + collections.size());
        for (Object collection : collections) {
            assertThrows(UnsupportedOperationException.class, () -> {
                if (collection instanceof Map<?, ?> map) {
                    map.clear();
                } else {
                    ((Collection<?>) collection).clear();
                }
            }, collection.toString());
        }
    }

    @Test
    void changingTheOriginalCollectionsDoesNotChangeASnapshot() throws IOException {
        Timetable source = new GtfsReader(TestFeed.SIMULATION).read(feed.write()).timetable();
        List<Station> stations = new ArrayList<>(source.stations());
        List<Service> services = new ArrayList<>(source.services());
        List<Trip> trips = new ArrayList<>(source.trips());
        Map<String, Map<String, TransferRules.Walk>> walks = new HashMap<>();
        source.transfers().walks().forEach((from, to) -> walks.put(from, new HashMap<>(to)));
        Timetable copy = new Timetable(stations, services, trips, new TransferRules(walks), source.feedInfo());

        stations.clear();
        services.clear();
        trips.clear();
        walks.values().forEach(Map::clear);
        walks.clear();
        assertEquals(source, copy);
    }

    @Test
    void notesFactsThatDoNotPreventUse() throws IOException {
        feed.append("calendar.txt", "SUMMER,1,1,1,1,1,1,1,20270401,20270630");
        feed.put("trips.txt", "route_id,service_id,trip_id,block_id\nR,DAILY,T1,B1\nR,SUMMER,T2,B1\n");
        feed.append("stop_times.txt", "T2,10:00:00,10:00:00,X,1\nT2,10:20:00,10:20:00,Y,2");
        List<String> notes = read(ImportLimits.DEFAULT).dataset().notes();

        assertTrue(notes.contains("Some services run for only part of the covered dates, 2027-01-01 to 2027-12-31"), notes.toString());
        assertTrue(notes.stream().anyMatch(note -> note.startsWith("Some trips are linked by block_id")), notes.toString());
    }

    @Test
    void onlyASimulationMayAssumeWalkingTimes() {
        assertThrows(IllegalArgumentException.class,
                () -> new DatasetSettings(Mode.SCHEDULED, "Real", "Operator", "Permission", Map.of(), OptionalInt.of(180)));

        // A real timetable may use assumed walks, but only when it is presented as a simulation.
        assertEquals(Mode.SIMULATION, DatasetSettings.simulation("Real trains, assumed walks", "Operator", 180).mode());
    }

    @Test
    void rejectsIncompleteIdentities() {
        assertThrows(IllegalArgumentException.class, () -> DatasetSettings.simulation(" ", "Source", 180));
        assertThrows(IllegalArgumentException.class, () -> DatasetSettings.simulation("Label", "", 180));
        assertThrows(IllegalArgumentException.class, () -> DatasetSettings.simulation("Label", "Source", -1));
        assertThrows(IllegalArgumentException.class, () -> DatasetSettings.scheduled("Label", "Source", " ", Map.of()));
        assertThrows(IllegalArgumentException.class,
                () -> DatasetSettings.scheduled("Label", "Source", "Permission", Map.of("X", -1)));
    }

    // ---- Coverage ----

    @Test
    void publishedDatesNarrowerThanTheCalendarLimitCoverage() throws IOException {
        feed.put("feed_info.txt", FEED_INFO + "Metro,20270301,20270331,\n");
        Timetable timetable = read(ImportLimits.DEFAULT).timetable();

        assertFalse(timetable.covers(LocalDate.of(2027, 2, 28)));
        assertTrue(timetable.covers(LocalDate.of(2027, 3, 1)));
        assertTrue(timetable.covers(LocalDate.of(2027, 3, 31)));
        assertFalse(timetable.covers(LocalDate.of(2027, 4, 1)));
        assertTrue(read(ImportLimits.DEFAULT).dataset().notes()
                .contains("Trains outside the published dates, 2027-03-01 to 2027-03-31, are not used"));
    }

    @Test
    void publishedDatesWiderThanTheCalendarMeanNoServiceOnTheExtraDates() throws IOException {
        feed.put("feed_info.txt", FEED_INFO + "Metro,20261201,20280131,\n");
        Timetable timetable = read(ImportLimits.DEFAULT).timetable();
        LocalDate afterTheCalendar = LocalDate.of(2028, 1, 15);

        assertTrue(timetable.covers(afterTheCalendar));
        assertFalse(timetable.hasTrainsOn(afterTheCalendar));
        assertFalse(timetable.covers(LocalDate.of(2028, 2, 1)));
        assertEquals(LocalDate.of(2028, 1, 31), timetable.coveredUntil());
    }

    @Test
    void withoutPublishedDatesTheCalendarDecides() throws IOException {
        for (String info : List.of("feed_publisher_name\nMetro\n", FEED_INFO + "Metro,,,\n", FEED_INFO)) {
            feed.put("feed_info.txt", info);
            Timetable timetable = read(ImportLimits.DEFAULT).timetable();

            assertFalse(timetable.covers(LocalDate.of(2026, 12, 31)));
            assertTrue(timetable.covers(LocalDate.of(2027, 1, 1)));
            assertFalse(timetable.covers(LocalDate.of(2028, 1, 1)));
        }
    }

    @Test
    void aMissingPublishedDateIsTakenFromTheCalendar() throws IOException {
        feed.put("feed_info.txt", FEED_INFO + "Metro,20270301,,\n");
        assertEquals(LocalDate.of(2027, 3, 1), read(ImportLimits.DEFAULT).timetable().coveredFrom());
        assertEquals(LocalDate.of(2027, 12, 31), read(ImportLimits.DEFAULT).timetable().coveredUntil());

        feed.put("feed_info.txt", FEED_INFO + "Metro,,20270331,\n");
        assertEquals(LocalDate.of(2027, 1, 1), read(ImportLimits.DEFAULT).timetable().coveredFrom());
        assertEquals(LocalDate.of(2027, 3, 31), read(ImportLimits.DEFAULT).timetable().coveredUntil());
    }

    @Test
    void lateTrainsFromBeforeThePublishedDatesAreNotReliedOn() throws IOException {
        // T1 leaves X at 23:51 and reaches Y at 01:10 the next morning.
        feed.put("feed_info.txt", FEED_INFO + "Metro,20270301,20270331,\n");
        Timetable timetable = read(ImportLimits.DEFAULT).timetable();
        LocalDate first = LocalDate.of(2027, 3, 1);

        assertTrue(timetable.runsFor(first).stream().noneMatch(run -> run.serviceDate().isBefore(first)));
        assertFalse(timetable.coversWindow(first, 0, 7200), "the night before is unknown");
        assertTrue(timetable.coversWindow(first.plusDays(1), 0, 7200));
        LocalDate last = LocalDate.of(2027, 3, 31);
        assertTrue(timetable.runsFor(last).stream().noneMatch(run -> run.serviceDate().isAfter(last)));
        assertTrue(timetable.runsFor(last).stream().anyMatch(run -> run.serviceDate().equals(last)
                && run.stopTimes().getLast().arrival() > Timetable.SECONDS_PER_DAY), "its own late train still runs");
    }

    @Test
    void rejectsPublishedDatesThatMakeNoSense() {
        feed.put("feed_info.txt", FEED_INFO + "Metro,20270101,soon,\n");
        feed.assertInvalid("feed_info.txt, row 2, feed_end_date: must be a real date");
        feed.put("feed_info.txt", FEED_INFO + "Metro,20270301,20270201,\n");
        feed.assertInvalid("feed_info.txt, row 2, feed_end_date: is before feed_start_date");
        feed.put("feed_info.txt", FEED_INFO + "Metro,,,\nMetro,,,\n");
        feed.assertInvalid("feed_info.txt must have only one row");
    }

    // ---- Archive ----

    @Test
    void rejectsArchivesThatCannotBeRead() throws IOException {
        byte[] valid = Files.readAllBytes(feed.write());
        for (byte[] content : List.of("not a zip".getBytes(StandardCharsets.UTF_8), Arrays.copyOf(valid, valid.length / 2),
                new byte[0])) {
            Path file = Files.write(folder.resolve("bad.zip"), content);
            assertUnreadable(file, ImportLimits.DEFAULT, "Cannot read bad.zip");
        }
        assertUnreadable(folder.resolve("nowhere.zip"), ImportLimits.DEFAULT, "Cannot read nowhere.zip");
    }

    @Test
    void changingTheFileDuringAnImportHasNoEffect() throws IOException {
        Path file = feed.write();
        byte[] original = Files.readAllBytes(file);
        TimetableSnapshot expected = new GtfsReader(TestFeed.SIMULATION, ImportLimits.DEFAULT, clock()).read(file);
        feed.replace("stops.txt", "Harbour", "Changed");
        feed.replace("stop_times.txt", "25:10:00,25:10:00", "26:00:00,26:00:00");
        Path changed = Files.copy(feed.write(), folder.resolve("changed.zip"));

        for (FileChange change : List.<FileChange>of(
                () -> Files.write(file, Files.readAllBytes(changed)),
                () -> Files.move(Files.copy(changed, folder.resolve("new.zip")), file, StandardCopyOption.REPLACE_EXISTING),
                () -> Files.writeString(file, "no longer a zip"),
                () -> Files.delete(file))) {
            Files.write(file, original);
            assertEquals(expected, new GtfsReader(TestFeed.SIMULATION, ImportLimits.DEFAULT, clockThat(change)).read(file));
        }
    }

    @Test
    void rejectsACopyTakenWhileTheFileWasBeingWritten() throws IOException {
        byte[] before = uncompressed("23:50:00");
        byte[] after = uncompressed("23:40:00");
        assertEquals(before.length, after.length);
        // The start of the old file followed by the end of the new one.
        byte[] mixed = after.clone();
        System.arraycopy(before, 0, mixed, 0, before.length / 2);

        assertUnreadable(Files.write(folder.resolve("mixed.zip"), mixed), ImportLimits.DEFAULT, "agency.txt is damaged");
    }

    @Test
    void deletesItsCopyAndKeepsTheOriginal() throws IOException {
        Path file = feed.write();
        GtfsArchive archive = new GtfsArchive(file, ImportLimits.DEFAULT);
        assertTrue(Files.exists(archive.copy));
        archive.close();

        assertFalse(Files.exists(archive.copy));
        assertTrue(Files.exists(file));
    }

    @Test
    void noticesASingleChangedCharacter() throws IOException {
        String agency = "agency_name,agency_timezone\nMetro,Asia/Kolkata\n";
        Path file = folder.resolve("archive.zip");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(file))) {
            zip.setLevel(Deflater.NO_COMPRESSION);
            zip.putNextEntry(new ZipEntry("agency.txt"));
            zip.write(agency.getBytes(StandardCharsets.UTF_8));
        }
        String bytes = Files.readString(file, StandardCharsets.ISO_8859_1);
        assertTrue(bytes.contains("Metro"));
        Files.writeString(file, bytes.replace("Metro", "Retro"), StandardCharsets.ISO_8859_1);

        assertUnreadable(file, ImportLimits.DEFAULT, "agency.txt is damaged");
    }

    @Test
    void limitsTheSizeOfTheArchiveAndOfItsUnpackedText() throws IOException {
        feed.append("agency.txt", " ".repeat(200_000));
        Path file = feed.write();
        long size = Files.size(file);
        assertTrue(size < 5_000, "the padding compresses well");

        assertUnreadable(file, new ImportLimits(size - 1, 1_000_000), "is larger than the limit");
        assertUnreadable(file, new ImportLimits(size, 100_000), "agency.txt passes the limit of 100000 bytes");
        assertThrows(IllegalArgumentException.class, () -> new ImportLimits(0, 1));
    }

    @Test
    void theUnpackedLimitCoversAllFilesTogether() throws IOException {
        Path file = feed.write();
        new GtfsReader(TestFeed.SIMULATION, new ImportLimits(10_000, 2_000), clock()).read(file);

        assertUnreadable(file, new ImportLimits(10_000, 300), "passes the limit of 300 bytes");
    }

    @Test
    void rejectsFilesThatAreNotCleanCsv() throws IOException {
        feed.replace("stops.txt", "Y,Harbour", "Y,\"Harbour");
        feed.assertInvalid("stops.txt is not a valid CSV file");
        feed.put("stops.txt", "stop_id,stop_id\nX,Y\n");
        feed.assertInvalid("stops.txt is not a valid CSV file");
    }

    @Test
    void rejectsTextThatIsNotUtf8() throws IOException {
        assertInvalidArchive("agency.txt is not valid UTF-8 text",
                entry("agency.txt", "agency_name,agency_timezone\nM\u00e9tro,Asia/Kolkata\n".getBytes(StandardCharsets.ISO_8859_1)));
    }

    @Test
    void explainsWhenFilesAreInsideAFolder() throws IOException {
        assertInvalidArchive("agency.txt must not be inside a folder of the archive", entry("gtfs/agency.txt", new byte[0]));
    }

    @Test
    void rejectsAFileThatAppearsTwice() throws IOException {
        byte[] agency = "agency_name,agency_timezone\nMetro,Asia/Kolkata\n".getBytes(StandardCharsets.UTF_8);
        Path file = archive(entry("agency.txt", agency), entry("agencz.txt", agency));
        // Java will not write two entries with one name, so rename the second one in the finished file.
        String bytes = Files.readString(file, StandardCharsets.ISO_8859_1).replace("agencz.txt", "agency.txt");
        Files.writeString(file, bytes, StandardCharsets.ISO_8859_1);

        ImportException problem = assertThrows(ImportException.class, () -> new GtfsReader(TestFeed.SIMULATION).read(file));
        assertEquals("agency.txt appears more than once in the archive", problem.getMessage());
    }

    /** Finds the collections in a record, in its components and in the elements of its collections. */
    private static void collect(Object value, List<Object> found) {
        if (value instanceof Map<?, ?> map) {
            found.add(map);
            map.values().forEach(element -> collect(element, found));
        } else if (value instanceof Collection<?> elements) {
            found.add(elements);
            elements.forEach(element -> collect(element, found));
        } else if (value instanceof Record) {
            assertFalse(Arrays.stream(value.getClass().getRecordComponents()).anyMatch(each -> each.getType().isArray()));
            for (RecordComponent component : value.getClass().getRecordComponents()) {
                try {
                    component.getAccessor().setAccessible(true);
                    collect(component.getAccessor().invoke(value), found);
                } catch (ReflectiveOperationException problem) {
                    throw new AssertionError(problem);
                }
            }
        }
    }

    private interface FileChange {
        void run() throws IOException;
    }

    /** The reader asks for the time after copying the file and before reading it, so this acts in between. */
    private static Clock clockThat(FileChange change) {
        return new Clock() {
            @Override
            public Instant instant() {
                try {
                    change.run();
                } catch (IOException problem) {
                    throw new UncheckedIOException(problem);
                }
                return NOW;
            }

            @Override
            public ZoneId getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(ZoneId zone) {
                return this;
            }
        };
    }

    private TimetableSnapshot read(ImportLimits limits) throws IOException {
        return new GtfsReader(TestFeed.SIMULATION, limits, clock()).read(feed.write());
    }

    private static Clock clock() {
        return Clock.fixed(NOW, ZoneOffset.UTC);
    }

    private static void assertUnreadable(Path file, ImportLimits limits, String message) {
        ImportException problem = assertThrows(ImportException.class,
                () -> new GtfsReader(TestFeed.SIMULATION, limits, clock()).read(file));
        assertEquals(Reason.UNREADABLE, problem.reason());
        assertTrue(problem.getMessage().contains(message), problem.getMessage());
    }

    private void assertInvalidArchive(String message, Map.Entry<String, byte[]> entry) throws IOException {
        Path file = archive(entry);
        ImportException problem = assertThrows(ImportException.class, () -> new GtfsReader(TestFeed.SIMULATION).read(file));
        assertEquals(Reason.INVALID_DATA, problem.reason());
        assertEquals(message, problem.getMessage());
    }

    @SafeVarargs
    private Path archive(Map.Entry<String, byte[]>... entries) throws IOException {
        Path file = folder.resolve("archive.zip");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(file))) {
            for (Map.Entry<String, byte[]> entry : entries) {
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                zip.write(entry.getValue());
            }
        }
        return file;
    }

    /** An archive whose bytes keep their positions when a time changes. */
    private byte[] uncompressed(String time) throws IOException {
        Path file = folder.resolve("uncompressed.zip");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(file))) {
            zip.setLevel(Deflater.NO_COMPRESSION);
            for (String name : List.of("agency.txt", "padding.txt")) {
                zip.putNextEntry(new ZipEntry(name));
                zip.write(("agency_name,agency_timezone\n" + time + ",Asia/Kolkata\n").getBytes(StandardCharsets.UTF_8));
            }
        }
        return Files.readAllBytes(file);
    }

    private static Map.Entry<String, byte[]> entry(String name, byte[] content) {
        return Map.entry(name, content);
    }
}
