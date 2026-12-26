package com.lasttrainhome.transit;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;

/**
 * Reads the sample timetables: small GTFS ZIPs in which every trip belongs to one daily service.
 *
 * <p>Feeds with weekday or dated services, frequencies, transfer rules, platforms or boarding
 * restrictions are rejected, because this reader cannot represent them.
 *
 * <p>The calendar's start and end dates are not checked, so an expired daily feed is still
 * accepted. Do not present the result as valid for a particular date.
 */
public final class GtfsReader {

    private static final CSVFormat CSV =
            CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).setTrim(true).get();

    private static final String TIMEZONE = "Asia/Kolkata";

    private static final List<String> DAYS =
            List.of("monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday");

    private static final List<String> UNSUPPORTED_FILES =
            List.of("calendar_dates.txt", "frequencies.txt", "transfers.txt");

    public Timetable read(Path zipFile) throws IOException {
        try (ZipFile zip = new ZipFile(zipFile.toFile())) {
            for (String fileName : UNSUPPORTED_FILES) {
                if (zip.getEntry(fileName) != null) {
                    throw new IllegalArgumentException(fileName + " is not supported");
                }
            }
            requireSupportedTimezone(zip);
            Set<String> services = readDailyServices(zip);
            List<Station> stations = readStations(zip);
            return new Timetable(stations, readTrips(zip, services, stations));
        }
    }

    private void requireSupportedTimezone(ZipFile zip) throws IOException {
        for (CSVRecord row : rows(zip, "agency.txt")) {
            String timezone = row.get("agency_timezone");
            if (!timezone.equals(TIMEZONE)) {
                throw new IllegalArgumentException("agency_timezone must be " + TIMEZONE + " but was '" + timezone + "'");
            }
        }
    }

    private Set<String> readDailyServices(ZipFile zip) throws IOException {
        Set<String> services = new HashSet<>();
        for (CSVRecord row : rows(zip, "calendar.txt")) {
            String id = requiredId(row, "service_id");
            if (!DAYS.stream().allMatch(day -> row.get(day).equals("1"))) {
                throw new IllegalArgumentException("Service " + id + " does not run every day, which is not supported");
            }
            if (!services.add(id)) {
                throw new IllegalArgumentException("Repeated service_id " + id);
            }
        }
        return services;
    }

    private List<Station> readStations(ZipFile zip) throws IOException {
        List<Station> stations = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (CSVRecord row : rows(zip, "stops.txt")) {
            String id = requiredId(row, "stop_id");
            requireDefault(row, "location_type", "0");
            requireDefault(row, "parent_station", "");
            if (!ids.add(id)) {
                throw new IllegalArgumentException("Repeated stop_id " + id);
            }
            stations.add(new Station(id, row.get("stop_name")));
        }
        return stations;
    }

    private List<Trip> readTrips(ZipFile zip, Set<String> services, List<Station> stations) throws IOException {
        // The inner map orders each trip's stops by stop_sequence, since rows may appear in any order.
        Map<String, TreeMap<Integer, StopTime>> stopsByTrip = new LinkedHashMap<>();
        Set<String> usedServices = new HashSet<>();
        for (CSVRecord row : rows(zip, "trips.txt")) {
            String serviceId = requiredId(row, "service_id");
            if (!services.contains(serviceId)) {
                throw new IllegalArgumentException("Unknown service_id " + serviceId + " in trips.txt");
            }
            usedServices.add(serviceId);
            String tripId = requiredId(row, "trip_id");
            if (stopsByTrip.put(tripId, new TreeMap<>()) != null) {
                throw new IllegalArgumentException("Repeated trip_id " + tripId);
            }
        }
        if (usedServices.size() > 1) {
            throw new IllegalArgumentException("Only one service_id is supported but found " + usedServices);
        }

        Set<String> stationIds = new HashSet<>(stations.stream().map(Station::id).toList());
        for (CSVRecord row : rows(zip, "stop_times.txt")) {
            String tripId = row.get("trip_id");
            String stationId = row.get("stop_id");
            TreeMap<Integer, StopTime> stops = stopsByTrip.get(tripId);
            if (stops == null || !stationIds.contains(stationId)) {
                throw new IllegalArgumentException("Unknown trip or stop in stop_times.txt: " + tripId + ", " + stationId);
            }
            requireDefault(row, "pickup_type", "0");
            requireDefault(row, "drop_off_type", "0");
            StopTime stopTime = new StopTime(stationId,
                    ServiceTime.parse(row.get("arrival_time")), ServiceTime.parse(row.get("departure_time")));
            if (stops.put(Integer.valueOf(row.get("stop_sequence")), stopTime) != null) {
                throw new IllegalArgumentException("Repeated stop_sequence in trip " + tripId);
            }
        }

        List<Trip> trips = new ArrayList<>();
        stopsByTrip.forEach((tripId, stops) -> {
            Trip trip = new Trip(tripId, List.copyOf(stops.values()));
            requireForwardInTime(trip);
            trips.add(trip);
        });
        return trips;
    }

    private String requiredId(CSVRecord row, String column) {
        String id = row.get(column);
        if (id.isEmpty()) {
            throw new IllegalArgumentException("Blank " + column + " in row " + row.getRecordNumber());
        }
        return id;
    }

    /** Optional GTFS columns may be absent or blank, which means the same as their default value. */
    private void requireDefault(CSVRecord row, String column, String defaultValue) {
        String value = row.isSet(column) ? row.get(column) : "";
        if (!value.isEmpty() && !value.equals(defaultValue)) {
            throw new IllegalArgumentException(
                    column + " " + value + " is not supported, in row " + row.getRecordNumber());
        }
    }

    private void requireForwardInTime(Trip trip) {
        if (trip.stopTimes().size() < 2) {
            throw new IllegalArgumentException("Trip " + trip.id() + " needs at least two stops");
        }
        int previousDeparture = 0;
        for (StopTime stop : trip.stopTimes()) {
            if (stop.arrival() < previousDeparture || stop.departure() < stop.arrival()) {
                throw new IllegalArgumentException("Trip " + trip.id() + " goes back in time at " + stop.stationId());
            }
            previousDeparture = stop.departure();
        }
    }

    private List<CSVRecord> rows(ZipFile zip, String fileName) throws IOException {
        ZipEntry entry = zip.getEntry(fileName);
        if (entry == null) {
            throw new IllegalArgumentException("Missing " + fileName);
        }
        try (InputStream content = zip.getInputStream(entry)) {
            String text = new String(content.readAllBytes(), StandardCharsets.UTF_8);
            // Some tools put a byte order mark first, which would otherwise join the first column name.
            String csv = text.startsWith("\uFEFF") ? text.substring(1) : text;
            try (CSVParser parser = CSVParser.parse(csv, CSV)) {
                return parser.getRecords();
            }
        }
    }
}
