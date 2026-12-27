package com.lasttrainhome.benchmark;

import com.lasttrainhome.transit.DatasetSettings;
import com.lasttrainhome.transit.GtfsReader;
import com.lasttrainhome.transit.ServiceTime;
import com.lasttrainhome.transit.TimetableSnapshot;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * A made-up metro network for measurements, written as a GTFS archive. The same size, shape and seed
 * always give the same timetable.
 *
 * <p>Lines have their own running times and intervals, trains wait 25 seconds at each stop, and each
 * direction has its own platform. The last trains arrive after midnight. Two thirds of the
 * interchanges publish a walking time, and the others leave it to be assumed.
 */
public record SyntheticNetwork(int stations, Shape shape, long seed) {

    public enum Shape {
        /** Every new line crosses the existing ones four times. */
        DENSE(4),
        /** Every new line joins the network at one station, so there is one way between most places. */
        SPARSE(1);

        private final int crossings;

        Shape(int crossings) {
            this.crossings = crossings;
        }
    }

    /** A Friday, so that the trains of a working day and of a weekend are both needed. */
    public static final LocalDate DATE = LocalDate.of(2027, 1, 15);

    private static final int DWELL_SECONDS = 25;
    private static final int[] INTERVALS = {4, 5, 6, 8, 10};

    private record Line(String id, List<String> stations, int[] ridingSeconds, int intervalMinutes, int first, int last) {
    }

    public TimetableSnapshot read() {
        try {
            Path file = Files.createTempFile("network", ".zip");
            try {
                write(file);
                return read(file);
            } finally {
                Files.delete(file);
            }
        } catch (IOException problem) {
            throw new UncheckedIOException(problem);
        }
    }

    public static TimetableSnapshot read(Path file) {
        return new GtfsReader(DatasetSettings.simulation("Simulation · benchmark", "SyntheticNetwork", 180)).read(file);
    }

    public void write(Path file) throws IOException {
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(file))) {
            for (Map.Entry<String, String> table : tables().entrySet()) {
                ZipEntry entry = new ZipEntry(table.getKey());
                entry.setTime(0); // Otherwise the archive, and so its version, would differ every time.
                zip.putNextEntry(entry);
                zip.write(table.getValue().getBytes(StandardCharsets.UTF_8));
            }
        }
    }

    private Map<String, String> tables() {
        Random random = new Random(seed);
        List<Line> lines = lines(random);
        StringBuilder stops = new StringBuilder("stop_id,stop_name,location_type,parent_station\n");
        StringBuilder transfers = new StringBuilder("from_stop_id,to_stop_id,transfer_type,min_transfer_time\n");
        Map<String, Integer> linesAt = new TreeMap<>();
        lines.forEach(line -> line.stations().forEach(station -> linesAt.merge(station, 1, Integer::sum)));
        linesAt.forEach((station, count) -> {
            stops.append(station).append(",Station ").append(station).append(",1,\n");
            if (count > 1 && random.nextInt(3) < 2) {
                int walk = 90 + 30 * random.nextInt(10);
                transfers.append(station).append(',').append(station).append(",2,").append(walk).append('\n');
            }
        });

        StringBuilder routes = new StringBuilder("route_id,route_long_name,route_type\n");
        StringBuilder trips = new StringBuilder("route_id,service_id,trip_id\n");
        StringBuilder times = new StringBuilder("trip_id,arrival_time,departure_time,stop_id,stop_sequence\n");
        for (Line line : lines) {
            routes.append(line.id()).append(",Line ").append(line.id()).append(",1\n");
            for (int direction = 0; direction < 2; direction++) {
                for (String station : line.stations()) {
                    stops.append(platform(station, line, direction)).append(",Station ").append(station)
                            .append(",0,").append(station).append('\n');
                }
                addTrips(line, direction, "WEEKDAY", line.intervalMinutes(), trips, times);
                addTrips(line, direction, "WEEKEND", line.intervalMinutes() + 3, trips, times);
            }
        }
        // A sorted map, so that the files always have the same order.
        return new TreeMap<>(Map.of(
                "agency.txt", "agency_name,agency_url,agency_timezone\nBenchmark,https://example.com,Asia/Kolkata\n",
                "calendar.txt", """
                        service_id,monday,tuesday,wednesday,thursday,friday,saturday,sunday,start_date,end_date
                        WEEKDAY,1,1,1,1,1,0,0,20270101,20271231
                        WEEKEND,0,0,0,0,0,1,1,20270101,20271231
                        """,
                "stops.txt", stops.toString(), "routes.txt", routes.toString(), "trips.txt", trips.toString(),
                "stop_times.txt", times.toString(), "transfers.txt", transfers.toString()));
    }

    private static void addTrips(
            Line line, int direction, String service, int interval, StringBuilder trips, StringBuilder times) {
        int stops = line.stations().size();
        // The directions are offset, so that trains do not all meet at the same moment.
        for (int start = line.first() + direction * 130; start <= line.last(); start += interval * 60) {
            String trip = line.id() + "-" + service.charAt(4) + direction + "-" + start;
            trips.append(line.id()).append(',').append(service).append(',').append(trip).append('\n');
            int now = start;
            for (int i = 0; i < stops; i++) {
                int stop = direction == 0 ? i : stops - 1 - i;
                times.append(trip).append(',').append(ServiceTime.format(now)).append(',')
                        .append(ServiceTime.format(now + DWELL_SECONDS)).append(',')
                        .append(platform(line.stations().get(stop), line, direction)).append(',').append(i + 1).append('\n');
                now += DWELL_SECONDS + (i + 1 < stops ? line.ridingSeconds()[direction == 0 ? stop : stop - 1] : 0);
            }
        }
    }

    private static String platform(String station, Line line, int direction) {
        return station + "-" + line.id() + direction;
    }

    /** Adds lines until every station exists. A new line consists of new stations and crossings. */
    private List<Line> lines(Random random) {
        int length = Math.clamp(stations / 12, 10, 26);
        List<Line> lines = new ArrayList<>();
        List<String> existing = new ArrayList<>();
        while (existing.size() < stations) {
            Set<Integer> crossings = new HashSet<>();
            Map<Integer, String> crossed = new HashMap<>();
            Set<String> used = new HashSet<>();
            while (!lines.isEmpty() && crossings.size() < shape.crossings) {
                int position = random.nextInt(length);
                String station = existing.get(random.nextInt(existing.size()));
                if (!crossings.contains(position) && used.add(station)) {
                    crossings.add(position);
                    crossed.put(position, station);
                }
            }
            List<String> stationsOnLine = new ArrayList<>();
            List<String> added = new ArrayList<>();
            for (int position = 0; position < length; position++) {
                if (crossed.containsKey(position)) {
                    stationsOnLine.add(crossed.get(position));
                } else if (existing.size() + added.size() < stations) {
                    String station = "S%03d".formatted(existing.size() + added.size());
                    added.add(station);
                    stationsOnLine.add(station);
                }
            }
            existing.addAll(added);
            int[] riding = random.ints(stationsOnLine.size() - 1L, 90, 211).toArray();
            lines.add(new Line("L" + lines.size(), stationsOnLine, riding, INTERVALS[random.nextInt(INTERVALS.length)],
                    5 * 3600 + 300 * random.nextInt(12), 23 * 3600 + 300 * random.nextInt(12)));
        }
        return lines;
    }
}
