package com.lasttrainhome.transit;

import static com.lasttrainhome.transit.GtfsTable.requiredId;
import static com.lasttrainhome.transit.GtfsTable.rows;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.zip.ZipFile;
import org.apache.commons.csv.CSVRecord;

/**
 * Reads stations, services and trips from a small GTFS ZIP.
 *
 * <p>Feeds with frequencies, transfer rules, platforms or boarding restrictions are rejected,
 * because this reader cannot represent them. Times are Asia/Kolkata local times. That zone has no
 * daylight saving, so a service day always starts at midnight and lasts 24 hours.
 */
public final class GtfsReader {

    private static final String TIMEZONE = "Asia/Kolkata";

    private static final List<String> UNSUPPORTED_FILES = List.of("frequencies.txt", "transfers.txt");

    public Timetable read(Path zipFile) throws IOException {
        try (ZipFile zip = new ZipFile(zipFile.toFile())) {
            for (String fileName : UNSUPPORTED_FILES) {
                if (zip.getEntry(fileName) != null) {
                    throw new IllegalArgumentException(fileName + " is not supported");
                }
            }
            requireSupportedTimezone(zip);
            List<Service> services = new CalendarReader().read(zip);
            List<Station> stations = readStations(zip);
            return new Timetable(stations, services, readTrips(zip, services, stations));
        }
    }

    private void requireSupportedTimezone(ZipFile zip) throws IOException {
        List<CSVRecord> agencies = rows(zip, "agency.txt");
        if (agencies.isEmpty()) {
            throw new IllegalArgumentException("agency.txt has no agency");
        }
        for (CSVRecord row : agencies) {
            String timezone = row.get("agency_timezone");
            if (!timezone.equals(TIMEZONE)) {
                throw new IllegalArgumentException("agency_timezone must be " + TIMEZONE + " but was '" + timezone + "'");
            }
        }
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

    private List<Trip> readTrips(ZipFile zip, List<Service> services, List<Station> stations) throws IOException {
        Set<String> serviceIds = new HashSet<>(services.stream().map(Service::id).toList());
        Map<String, String> serviceByTrip = new LinkedHashMap<>();
        // The inner map orders each trip's stops by stop_sequence, since rows may appear in any order.
        Map<String, TreeMap<Integer, StopTime>> stopsByTrip = new LinkedHashMap<>();
        for (CSVRecord row : rows(zip, "trips.txt")) {
            String serviceId = requiredId(row, "service_id");
            if (!serviceIds.contains(serviceId)) {
                throw new IllegalArgumentException("Unknown service_id " + serviceId + " in trips.txt");
            }
            String tripId = requiredId(row, "trip_id");
            if (stopsByTrip.put(tripId, new TreeMap<>()) != null) {
                throw new IllegalArgumentException("Repeated trip_id " + tripId);
            }
            serviceByTrip.put(tripId, serviceId);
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
            Trip trip = new Trip(tripId, serviceByTrip.get(tripId), List.copyOf(stops.values()));
            requireForwardInTime(trip);
            trips.add(trip);
        });
        return trips;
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
}
