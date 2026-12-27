package com.lasttrainhome.transit;

import java.util.Map;

/** A station. If it has separate platforms, their labels are listed by platform ID. */
public record Station(String id, String name, Map<String, String> platforms) {

    public Station {
        platforms = Map.copyOf(platforms);
    }

    public Station(String id, String name) {
        this(id, name, Map.of());
    }
}
