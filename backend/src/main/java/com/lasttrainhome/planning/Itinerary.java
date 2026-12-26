package com.lasttrainhome.planning;

import com.lasttrainhome.routing.Journey;

/** One person's travel to the meeting and home again. */
public record Itinerary(Participant participant, Journey outbound, Journey homeward) {
}
