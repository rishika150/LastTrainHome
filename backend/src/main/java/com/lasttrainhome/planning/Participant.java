package com.lasttrainhome.planning;

/** Someone joining the meeting. Times are seconds from the start of the service day. */
public record Participant(String name, String originId, String homeId, int availableFrom, int homeBy) {

    public Participant {
        if (homeBy <= availableFrom) {
            throw new IllegalArgumentException(name + " must be available before their home deadline");
        }
    }
}
