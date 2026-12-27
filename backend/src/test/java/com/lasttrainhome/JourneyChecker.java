package com.lasttrainhome;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lasttrainhome.routing.Change;
import com.lasttrainhome.routing.Journey;
import com.lasttrainhome.routing.Ride;
import com.lasttrainhome.transit.Service;
import com.lasttrainhome.transit.StopTime;
import com.lasttrainhome.transit.Timetable;
import com.lasttrainhome.transit.TransferRules.Walk;
import com.lasttrainhome.transit.Trip;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Collections;
import java.util.List;

/**
 * Checks a journey directly against the timetable and transfer rules, without using the graph or
 * the list of trains prepared for it.
 */
public final class JourneyChecker {

    private final Timetable timetable;
    private final LocalDate travelDate;
    private final int buffer;

    public JourneyChecker(Timetable timetable, LocalDate travelDate, int buffer) {
        this.timetable = timetable;
        this.travelDate = travelDate;
        this.buffer = buffer;
    }

    public void check(Journey journey, int from, int until, int maxChanges) {
        List<Ride> rides = journey.rides();
        assertTrue(journey.departure() >= from && journey.arrival() <= until, "outside the time window");
        if (rides.isEmpty()) {
            assertEquals(journey.originId(), journey.destinationId());
            assertEquals(0, journey.durationSeconds());
            assertEquals(List.of(), journey.changes());
            return;
        }
        assertTrue(rides.size() <= maxChanges + 1, "too many changes");
        assertEquals(rides.size() - 1, journey.changes().size());
        assertEquals(journey.originId(), rides.getFirst().boarding().stationId());
        assertEquals(journey.destinationId(), rides.getLast().alighting().stationId());
        assertEquals(journey.departure(), rides.getFirst().boarding().departure());
        assertEquals(journey.arrival(), rides.getLast().alighting().arrival());

        int riding = 0;
        for (Ride ride : rides) {
            checkRide(ride);
            riding += ride.alighting().arrival() - ride.boarding().departure();
        }
        for (int i = 1; i < rides.size(); i++) {
            checkChange(rides.get(i - 1), rides.get(i), journey.changes().get(i - 1));
        }
        assertEquals(journey.durationSeconds(), riding + journey.walkingSeconds() + journey.waitingSeconds());
    }

    private void checkRide(Ride ride) {
        Trip trip = timetable.trips().stream().filter(each -> each.id().equals(ride.tripId())).findFirst().orElseThrow();
        Service service = timetable.services().stream()
                .filter(each -> each.id().equals(trip.serviceId())).findFirst().orElseThrow();
        assertTrue(service.runsOn(ride.serviceDate()), "train does not run on " + ride.serviceDate());

        int shift = (int) ChronoUnit.DAYS.between(travelDate, ride.serviceDate()) * Timetable.SECONDS_PER_DAY;
        List<StopTime> scheduled = trip.stopTimes().stream()
                .map(stop -> new StopTime(stop.stationId(), stop.platformId(), stop.arrival() + shift,
                        stop.departure() + shift, stop.canBoard(), stop.canAlight()))
                .toList();
        assertTrue(ride.stops().size() >= 2, "a ride needs two stops");
        assertTrue(Collections.indexOfSubList(scheduled, ride.stops()) >= 0, "stops do not match the timetable");
        assertTrue(ride.boarding().canBoard(), "boarding is not allowed");
        assertTrue(ride.alighting().canAlight(), "getting off is not allowed");
    }

    private void checkChange(Ride before, Ride after, Change change) {
        StopTime arrival = before.alighting();
        StopTime departure = after.boarding();
        assertEquals(arrival.stationId(), departure.stationId(), "rides do not meet");
        assertEquals(arrival.stationId(), change.stationId());
        assertFalse(before.tripId().equals(after.tripId()) && before.serviceDate().equals(after.serviceDate()),
                "one train is split into two rides");

        Walk walk = timetable.transfers().walk(arrival.platformId(), departure.platformId()).orElseThrow();
        int gap = departure.departure() - arrival.arrival();
        assertTrue(gap >= walk.seconds() + buffer, "not enough time to change");
        assertEquals(walk.seconds(), change.walkingSeconds());
        assertEquals(gap, change.walkingSeconds() + change.waitingSeconds());
        assertEquals(walk.assumed(), change.walkAssumed());
    }
}
