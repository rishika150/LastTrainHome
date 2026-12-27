package com.lasttrainhome.transit;

import com.lasttrainhome.transit.ImportException.Reason;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Imports a GTFS ZIP, stopping at the first problem.
 *
 * <p>Anything that could produce a misleading journey is rejected instead of being ignored. Times
 * are Asia/Kolkata local times. That zone has no daylight saving, so a service day always starts at
 * midnight and lasts 24 hours.
 */
public final class GtfsReader {

    private static final String TIMEZONE = "Asia/Kolkata";
    private static final String METRO = "1";

    private final DatasetSettings settings;
    private final ImportLimits limits;
    private final Clock clock;

    public GtfsReader(DatasetSettings settings) {
        this(settings, ImportLimits.DEFAULT, Clock.systemUTC());
    }

    public GtfsReader(DatasetSettings settings, ImportLimits limits, Clock clock) {
        this.settings = settings;
        this.limits = limits;
        this.clock = clock;
    }

    public TimetableSnapshot read(Path zipFile) {
        try (GtfsArchive archive = new GtfsArchive(zipFile, limits)) {
            Instant importedAt = clock.instant();
            List<String> notes = new ArrayList<>();
            Timetable timetable = readTimetable(archive, notes);
            addNotes(notes, timetable);
            return new TimetableSnapshot(new DatasetInfo(settings, timetable.feedInfo().version(), archive.checksum(),
                    timetable.coveredFrom(), timetable.coveredUntil(), importedAt, notes), timetable);
        }
    }

    private Timetable readTimetable(GtfsArchive archive, List<String> notes) {
        if (archive.contains("frequencies.txt")) {
            throw new ImportException(Reason.UNSUPPORTED, "frequencies.txt is not supported, because it gives no exact times");
        }
        Set<String> agencyIds = readAgencies(archive);
        Map<String, Route> routes = readRoutes(archive, agencyIds);
        List<Service> services = new CalendarReader().read(archive);
        StopReader stops = new StopReader(archive);
        List<Trip> trips = readTrips(archive, routes, services, stops.stationByPlatform(), notes);
        TransferRules transfers = new TransferReader(stops.stationByPlatform(), settings).read(archive);
        return new Timetable(stops.stations(), services, trips, transfers, readFeedInfo(archive));
    }

    private Set<String> readAgencies(GtfsArchive archive) {
        List<GtfsRow> rows = archive.rows("agency.txt", "agency_timezone");
        Set<String> ids = new HashSet<>();
        for (GtfsRow row : rows) {
            String timezone = row.required("agency_timezone");
            if (!timezone.equals(TIMEZONE)) {
                throw row.unsupported("agency_timezone", "must be " + TIMEZONE + " but was '" + timezone + "'");
            }
            // The ID may be left out only when there is a single agency.
            String id = rows.size() > 1 ? row.required("agency_id") : row.optional("agency_id");
            if (!ids.add(id)) {
                throw row.invalid("agency_id", id + " is repeated");
            }
        }
        if (ids.isEmpty()) {
            throw new ImportException(Reason.INVALID_DATA, "agency.txt has no agency");
        }
        return ids;
    }

    private Map<String, Route> readRoutes(GtfsArchive archive, Set<String> agencyIds) {
        Map<String, Route> routes = new HashMap<>();
        for (GtfsRow row : archive.rows("routes.txt", "route_id", "route_type")) {
            String id = row.required("route_id");
            if (routes.put(id, new Route(id, routeName(row), routeColor(row))) != null) {
                throw row.invalid("route_id", id + " is repeated");
            }
            String agencyId = agencyIds.size() > 1 ? row.required("agency_id") : row.optional("agency_id");
            if (!agencyId.isEmpty() && !agencyIds.contains(agencyId)) {
                throw row.invalid("agency_id", agencyId + " is not in agency.txt");
            }
            String type = row.required("route_type");
            if (!type.equals(METRO)) {
                throw row.unsupported("route_type", "must be " + METRO + " (metro) but was '" + type + "'");
            }
        }
        return routes;
    }

    private static String routeName(GtfsRow row) {
        return Stream.of("route_long_name", "route_short_name", "route_id").map(row::optional)
                .filter(name -> !name.isEmpty()).findFirst().orElseThrow();
    }

    private static Optional<String> routeColor(GtfsRow row) {
        String color = row.optional("route_color");
        if (!color.matches("([0-9A-Fa-f]{6})?")) {
            throw row.invalid("route_color", "must be six hexadecimal digits but was '" + color + "'");
        }
        return color.isEmpty() ? Optional.empty() : Optional.of(color.toUpperCase(Locale.ROOT));
    }

    private List<Trip> readTrips(GtfsArchive archive, Map<String, Route> routes, List<Service> services,
            Map<String, String> stationByPlatform, List<String> notes) {
        Set<String> serviceIds = services.stream().map(Service::id).collect(Collectors.toSet());
        Map<String, Route> routeByTrip = new HashMap<>();
        Map<String, String> serviceByTrip = new HashMap<>();
        // The inner map orders each trip's stops by stop_sequence, since rows may appear in any order.
        Map<String, TreeMap<Integer, StopTime>> stopsByTrip = new LinkedHashMap<>();
        Set<String> blockIds = new HashSet<>();
        boolean linkedTrips = false;
        for (GtfsRow row : archive.rows("trips.txt", "route_id", "service_id", "trip_id")) {
            requireKnown(row, "route_id", routes.keySet(), "routes.txt");
            requireKnown(row, "service_id", serviceIds, "the calendar");
            String tripId = row.required("trip_id");
            if (stopsByTrip.put(tripId, new TreeMap<>()) != null) {
                throw row.invalid("trip_id", tripId + " is repeated");
            }
            routeByTrip.put(tripId, routes.get(row.required("route_id")));
            serviceByTrip.put(tripId, row.required("service_id"));
            String blockId = row.optional("block_id");
            linkedTrips |= !blockId.isEmpty() && !blockIds.add(blockId);
        }
        if (linkedTrips) {
            notes.add("Some trips are linked by block_id. Staying on such a train is counted as a change");
        }
        if (stopsByTrip.isEmpty()) {
            throw new ImportException(Reason.INVALID_DATA, "trips.txt has no trips");
        }

        for (GtfsRow row : archive.rows("stop_times.txt",
                "trip_id", "arrival_time", "departure_time", "stop_id", "stop_sequence")) {
            requireKnown(row, "trip_id", stopsByTrip.keySet(), "trips.txt");
            requireKnown(row, "stop_id", stationByPlatform.keySet(), "stops.txt as a place where trains call");
            TreeMap<Integer, StopTime> stops = stopsByTrip.get(row.required("trip_id"));
            if (stops.put(sequence(row), readStopTime(row, stationByPlatform)) != null) {
                throw row.invalid("stop_sequence", row.required("stop_sequence") + " is repeated in trip " + row.required("trip_id"));
            }
        }

        List<Trip> trips = new ArrayList<>();
        stopsByTrip.forEach((tripId, stops) -> {
            requireForwardInTime(tripId, stops);
            trips.add(new Trip(tripId, routeByTrip.get(tripId), serviceByTrip.get(tripId), List.copyOf(stops.values())));
        });
        return trips;
    }

    private static StopTime readStopTime(GtfsRow row, Map<String, String> stationByPlatform) {
        if (row.optional("timepoint").equals("0")) {
            throw row.unsupported("timepoint", "0 means that the times are approximate, and exact times are needed");
        }
        String platformId = row.required("stop_id");
        return new StopTime(stationByPlatform.get(platformId), platformId, time(row, "arrival_time"), time(row, "departure_time"),
                isAllowed(row, "pickup_type"), isAllowed(row, "drop_off_type"));
    }

    private static int time(GtfsRow row, String column) {
        if (row.optional(column).isEmpty()) {
            throw row.unsupported(column, "is blank, and every stop needs an exact time");
        }
        try {
            return ServiceTime.parse(row.required(column));
        } catch (IllegalArgumentException problem) {
            throw row.invalid(column, problem.getMessage());
        }
    }

    private static int sequence(GtfsRow row) {
        String text = row.required("stop_sequence");
        if (!text.matches("\\d{1,9}")) {
            throw row.invalid("stop_sequence", "must be a whole number from 0 but was '" + text + "'");
        }
        return Integer.parseInt(text);
    }

    /** Reads pickup_type or drop_off_type, where 0 or blank means yes and 1 means no. */
    private static boolean isAllowed(GtfsRow row, String column) {
        String type = row.optional(column);
        return switch (type) {
            case "", "0" -> true;
            case "1" -> false;
            case "2", "3" -> throw row.unsupported(column, type + " means that passengers must make an arrangement");
            default -> throw row.invalid(column, "must be from 0 to 3 but was '" + type + "'");
        };
    }

    private static void requireKnown(GtfsRow row, String column, Set<String> known, String where) {
        String id = row.required(column);
        if (!known.contains(id)) {
            throw row.invalid(column, id + " is not in " + where);
        }
    }

    private static void requireForwardInTime(String tripId, TreeMap<Integer, StopTime> stops) {
        if (stops.size() < 2) {
            throw new ImportException(Reason.INVALID_DATA, "stop_times.txt, trip " + tripId + ": needs at least two stops");
        }
        int previousDeparture = 0;
        for (Map.Entry<Integer, StopTime> stop : stops.entrySet()) {
            if (stop.getValue().arrival() < previousDeparture || stop.getValue().departure() < stop.getValue().arrival()) {
                throw new ImportException(Reason.INVALID_DATA,
                        "stop_times.txt, trip " + tripId + ", stop_sequence " + stop.getKey() + ": goes back in time");
            }
            previousDeparture = stop.getValue().departure();
        }
    }

    private static FeedInfo readFeedInfo(GtfsArchive archive) {
        if (!archive.contains("feed_info.txt")) {
            return FeedInfo.NONE;
        }
        List<GtfsRow> rows = archive.rows("feed_info.txt");
        if (rows.isEmpty()) {
            return FeedInfo.NONE;
        }
        if (rows.size() > 1) {
            throw new ImportException(Reason.INVALID_DATA, "feed_info.txt must have only one row of information");
        }
        GtfsRow row = rows.getFirst();
        Optional<LocalDate> start = optionalDate(row, "feed_start_date");
        Optional<LocalDate> end = optionalDate(row, "feed_end_date");
        if (start.isPresent() && end.isPresent() && end.get().isBefore(start.get())) {
            throw row.invalid("feed_end_date", "is before feed_start_date");
        }
        return new FeedInfo(Optional.of(row.optional("feed_version")).filter(version -> !version.isEmpty()), start, end);
    }

    private static Optional<LocalDate> optionalDate(GtfsRow row, String column) {
        return row.optional(column).isEmpty() ? Optional.empty() : Optional.of(row.date(column));
    }

    /** Facts that a person should know, although none of them makes a journey wrong. */
    private void addNotes(List<String> notes, Timetable timetable) {
        settings.assumedWalkingSeconds().ifPresent(seconds -> notes.add(
                "Where no walking time is published or reviewed, changing trains is assumed to take " + seconds + " seconds"));
        LocalDate from = timetable.coveredFrom();
        LocalDate until = timetable.coveredUntil();
        if (timetable.services().stream().anyMatch(each -> each.firstDate().isBefore(from) || each.lastDate().isAfter(until))) {
            notes.add("Trains outside the published dates, " + from + " to " + until + ", are not used");
        }
        if (timetable.services().stream().anyMatch(each -> each.firstDate().isAfter(from) || each.lastDate().isBefore(until))) {
            notes.add("Some services run for only part of the covered dates, " + from + " to " + until);
        }
    }
}
