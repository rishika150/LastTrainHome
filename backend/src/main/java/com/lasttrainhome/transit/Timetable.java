package com.lasttrainhome.transit;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** An immutable timetable. Sorting by ID keeps results independent of row order in the source file. */
public record Timetable(List<Station> stations, List<Service> services, List<Trip> trips, TransferRules transfers,
        FeedInfo feedInfo) {

    public static final int SECONDS_PER_DAY = 24 * 60 * 60;

    public Timetable {
        stations = stations.stream().sorted(Comparator.comparing(Station::id)).toList();
        services = services.stream().sorted(Comparator.comparing(Service::id)).toList();
        trips = trips.stream().sorted(Comparator.comparing(Trip::id)).toList();
    }

    /**
     * Whether the timetable can be relied on for a date, including to say that nothing runs.
     *
     * <p>Dates published by the feed decide this when it gives any. A published period that is longer
     * than the calendar states that there is no service on the extra dates, and trains outside the
     * period are not reliable. Otherwise a date is covered when at least one service covers it.
     */
    public boolean covers(LocalDate date) {
        if (feedInfo.hasDates()) {
            return !date.isBefore(coveredFrom()) && !date.isAfter(coveredUntil());
        }
        return services.stream().anyMatch(service -> service.covers(date));
    }

    /** The first covered date. Where the feed publishes none, it is the first date of any service. */
    public LocalDate coveredFrom() {
        return feedInfo.start().orElseGet(() ->
                services.stream().map(Service::firstDate).min(Comparator.naturalOrder()).orElseThrow());
    }

    /** The last covered date. Where the feed publishes none, it is the last date of any service. */
    public LocalDate coveredUntil() {
        return feedInfo.end().orElseGet(() ->
                services.stream().map(Service::lastDate).max(Comparator.naturalOrder()).orElseThrow());
    }

    public boolean hasStation(String stationId) {
        return stations.stream().anyMatch(station -> station.id().equals(stationId));
    }

    /** Whether any train starts on a service date. After midnight, trains of the date before may run as well. */
    public boolean hasTrainsOn(LocalDate serviceDate) {
        return !tripsOn(serviceDate).isEmpty();
    }

    /**
     * Whether a train of any service date can be ridden for at least one stop between two times, both
     * included. The times count from midnight on the travel date.
     */
    public boolean hasRideBetween(LocalDate travelDate, int from, int until) {
        return runsFor(travelDate, until).stream().anyMatch(run -> hasRide(run.stopTimes(), from, until));
    }

    /**
     * Returns the trains that can be used from midnight on the travel date until the end of the
     * next day. Each service date decides for itself whether its trains run.
     */
    public List<TrainRun> runsFor(LocalDate travelDate) {
        return runsFor(travelDate, 2 * SECONDS_PER_DAY);
    }

    /**
     * The same, without trains that start only after a time, which counts from midnight too. One that starts
     * exactly then is kept, because it may reach its next stop in the same second.
     */
    public List<TrainRun> runsFor(LocalDate travelDate, int until) {
        List<TrainRun> runs = new ArrayList<>();
        for (int day = -latestArrival() / SECONDS_PER_DAY; day <= 1; day++) {
            LocalDate serviceDate = travelDate.plusDays(day);
            for (Trip trip : tripsOn(serviceDate)) {
                List<StopTime> usable = shiftedStops(trip, day * SECONDS_PER_DAY);
                if (usable.size() > 1 && usable.getFirst().departure() <= until) {
                    runs.add(new TrainRun(trip.id(), serviceDate, usable));
                }
            }
        }
        return runs;
    }

    /**
     * Whether every service date whose trains could run between two times is covered. The times count
     * from midnight on the travel date. If not, a journey may exist that this timetable cannot show.
     */
    public boolean coversWindow(LocalDate travelDate, int from, int until) {
        int latestArrival = latestArrival();
        for (int day = -latestArrival / SECONDS_PER_DAY; day <= 1; day++) {
            int midnight = day * SECONDS_PER_DAY;
            boolean overlaps = midnight < until && midnight + latestArrival > from;
            // They share only one second, which matters if this timetable has trains that need no longer.
            boolean touches = midnight == until || midnight + latestArrival == from;
            boolean couldMatter = overlaps || touches && trips.stream()
                    .anyMatch(trip -> hasRide(trip.stopTimes(), from - midnight, until - midnight));
            if (couldMatter && !covers(travelDate.plusDays(day))) {
                return false;
            }
        }
        return true;
    }

    private static boolean hasRide(List<StopTime> stops, int from, int until) {
        for (int stop = 0; stop + 1 < stops.size(); stop++) {
            if (stops.get(stop).departure() >= from && stops.get(stop + 1).arrival() <= until) {
                return true;
            }
        }
        return false;
    }

    private int latestArrival() {
        return trips.stream().mapToInt(trip -> trip.stopTimes().getLast().arrival()).max().orElse(0);
    }

    private List<Trip> tripsOn(LocalDate serviceDate) {
        if (!covers(serviceDate)) {
            return List.of();
        }
        Set<String> running = new HashSet<>();
        for (Service service : services) {
            if (service.runsOn(serviceDate)) {
                running.add(service.id());
            }
        }
        return trips.stream().filter(trip -> running.contains(trip.serviceId())).toList();
    }

    /** Moves a trip onto the travel date's timeline, leaving out stops it left before that date began. */
    private static List<StopTime> shiftedStops(Trip trip, int shift) {
        if (shift == 0) {
            return trip.stopTimes();
        }
        return trip.stopTimes().stream()
                .filter(stop -> stop.departure() + shift >= 0)
                .map(stop -> stop.shiftedBy(shift))
                .toList();
    }
}
