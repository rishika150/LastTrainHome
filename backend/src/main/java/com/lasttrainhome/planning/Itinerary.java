package com.lasttrainhome.planning;

import com.lasttrainhome.routing.Journey;
import java.util.List;

/** One person's travel to the meeting and home again, and what happens if they miss a connection home. */
public record Itinerary(
        Participant participant, Journey outbound, Journey homeward, List<MissedConnection> missedConnections) {

    public Itinerary {
        missedConnections = List.copyOf(missedConnections);
    }

    /**
     * The part of the person's time window that is not available at the meeting. It includes waiting
     * before the first train and any time to spare at home, so it is longer than the time travelling.
     */
    public int reservedSeconds() {
        return outbound.arrival() - participant.availableFrom() + participant.homeBy() - homeward.departure();
    }

    public int changes() {
        return outbound.changes().size() + homeward.changes().size();
    }
}
