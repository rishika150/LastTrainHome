package com.lasttrainhome.routing;

import java.util.List;

/** Travel between two stations. It has no rides when the person is already where they need to be. */
public record Journey(int departure, int arrival, List<Ride> rides) {

    public Journey {
        rides = List.copyOf(rides);
    }

    static Journey stayingPut(int time) {
        return new Journey(time, time, List.of());
    }

    static Journey direct(Ride ride) {
        return new Journey(ride.departure(), ride.arrival(), List.of(ride));
    }
}
