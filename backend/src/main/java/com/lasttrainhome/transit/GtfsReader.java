package com.lasttrainhome.transit;

import static com.lasttrainhome.transit.GtfsTable.requiredId;
import static com.lasttrainhome.transit.GtfsTable.rows;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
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
 * <p>Frequencies, station entrances and stops that need arranging by phone or with the driver are
 * rejected, because this reader cannot represent them. Times are Asia/Kolkata local times. That zone has no
 * daylight saving, so a service day always starts at midnight and lasts 24 hours.
 */
public final class GtfsReader {

    private static final String TIMEZONE = "Asia/Kolkata";

    private final WalkingDefaults walkingDefaults;

    public GtfsReader(WalkingDefaults walkingDefaults) {
        this.walkingDefaults = walkingDefaults;
    }

    public Timetable read(Path zipFile) throws IOException {
        try (ZipFile zip = new ZipFile(zipFile.toFile())) {
            if (zip.getEntry("frequencies.txt") != null) {
                throw new IllegalArgumentException("frequencies.txt is not supported");
            }
            requireSupportedTimezone(zip);
            List<Service> services = new CalendarReader().read(zip);
            List<CSVRecord> stops = rows(zip, "stops.txt");
            List<Station> stations = readStations(stops);
            Map<String, String> stationByPlatform = readPlatforms(stops);
            List<Trip> trips = readTrips(zip, services, stationByPlatform);
            return new Timetable(stations, services, trips,
                    new TransferReader(stationByPlatform, walkingDefaults).read(zip));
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

    /** A stop is a station when it has no parent. Its platforms, if any, are listed as separate stops. */
    private List<Station> readStations(List<CSVRecord> stops) {
        List<Station> stations = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (CSVRecord row : stops) {
            String id = requiredId(row, "stop_id");
            if (!ids.add(id)) {
                throw new IllegalArgumentException("Repeated stop_id " + id);
            }
            if (parent(row).isEmpty()) {
                stations.add(new Station(id, row.get("stop_name")));
            } else if (isStation(row)) {
                throw new IllegalArgumentException("Station " + id + " cannot have a parent_station");
            }
        }
        return stations;
    }

    /** Maps each stop where trains can call to its station. */
    private Map<String, String> readPlatforms(List<CSVRecord> stops) {
        Set<String> parents = new HashSet<>();
        for (CSVRecord row : stops) {
            if (isStation(row)) {
                parents.add(row.get("stop_id"));
            }
        }
        Map<String, String> stationByPlatform = new HashMap<>();
        for (CSVRecord row : stops) {
            String id = row.get("stop_id");
            String parent = parent(row);
            if (!parent.isEmpty() && !parents.contains(parent)) {
                throw new IllegalArgumentException("Stop " + id + " has parent_station " + parent + ", which is not a station");
            }
            if (!isStation(row)) {
                stationByPlatform.put(id, parent.isEmpty() ? id : parent);
            }
        }
        return stationByPlatform;
    }

    private List<Trip> readTrips(ZipFile zip, List<Service> services, Map<String, String> stationByPlatform)
            throws IOException {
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

        for (CSVRecord row : rows(zip, "stop_times.txt")) {
            String tripId = row.get("trip_id");
            String platformId = row.get("stop_id");
            String stationId = stationByPlatform.get(platformId);
            TreeMap<Integer, StopTime> stops = stopsByTrip.get(tripId);
            if (stops == null || stationId == null) {
                throw new IllegalArgumentException("Unknown trip or stop in stop_times.txt: " + tripId + ", " + platformId);
            }
            StopTime stopTime = new StopTime(stationId, platformId,
                    ServiceTime.parse(row.get("arrival_time")), ServiceTime.parse(row.get("departure_time")),
                    isAllowed(row, "pickup_type"), isAllowed(row, "drop_off_type"));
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

    private static boolean isStation(CSVRecord row) {
        String type = optional(row, "location_type");
        return switch (type) {
            case "", "0" -> false;
            case "1" -> true;
            default -> throw unsupported("location_type", type, row);
        };
    }

    private static String parent(CSVRecord row) {
        return optional(row, "parent_station");
    }

    /** Reads pickup_type or drop_off_type, where 0 or blank means yes and 1 means no. */
    private static boolean isAllowed(CSVRecord row, String column) {
        String type = optional(row, column);
        return switch (type) {
            case "", "0" -> true;
            case "1" -> false;
            default -> throw unsupported(column, type, row);
        };
    }

    private static String optional(CSVRecord row, String column) {
        return row.isSet(column) ? row.get(column) : "";
    }

    private static IllegalArgumentException unsupported(String column, String value, CSVRecord row) {
        return new IllegalArgumentException(
                column + " " + value + " is not supported, in row " + row.getRecordNumber());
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
