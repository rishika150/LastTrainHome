package com.lasttrainhome.transit;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Reads stations and their platforms from stops.txt. */
final class StopReader {

    private final List<Station> stations = new ArrayList<>();
    private final Map<String, String> stationByPlatform = new HashMap<>();

    StopReader(GtfsArchive archive) {
        List<GtfsRow> rows = archive.rows("stops.txt", "stop_id", "stop_name");
        Set<String> ids = new HashSet<>();
        Set<String> parents = new HashSet<>();
        Map<String, Map<String, String>> platforms = new HashMap<>();
        Map<String, String> names = new LinkedHashMap<>();
        for (GtfsRow row : rows) {
            String id = row.required("stop_id");
            if (!ids.add(id)) {
                throw row.invalid("stop_id", id + " is repeated");
            }
            String name = row.required("stop_name");
            // A stop without a parent is a station. Its platforms, if any, are listed as separate stops.
            String parent = row.optional("parent_station");
            if (parent.isEmpty()) {
                names.put(id, name);
            } else {
                String code = row.optional("platform_code");
                platforms.computeIfAbsent(parent, key -> new HashMap<>()).put(id, code.isEmpty() ? name : code);
            }
            if (isStation(row)) {
                parents.add(id);
            }
        }
        for (GtfsRow row : rows) {
            readPlatform(row, parents);
        }
        names.forEach((id, name) -> stations.add(new Station(id, name, platforms.getOrDefault(id, Map.of()))));
    }

    List<Station> stations() {
        return stations;
    }

    /** Maps each stop where trains can call to its station. */
    Map<String, String> stationByPlatform() {
        return stationByPlatform;
    }

    private void readPlatform(GtfsRow row, Set<String> parents) {
        String id = row.required("stop_id");
        String parent = row.optional("parent_station");
        if (!parent.isEmpty() && isStation(row)) {
            throw row.invalid("parent_station", "must be blank because " + id + " is a station");
        }
        if (!parent.isEmpty() && !parents.contains(parent)) {
            throw row.invalid("parent_station", parent + " is not a station");
        }
        if (!isStation(row)) {
            stationByPlatform.put(id, parent.isEmpty() ? id : parent);
        }
    }

    private static boolean isStation(GtfsRow row) {
        String type = row.optional("location_type");
        return switch (type) {
            case "", "0" -> false;
            case "1" -> true;
            case "2", "3", "4" -> throw row.unsupported("location_type", type + " (only stations and platforms are supported)");
            default -> throw row.invalid("location_type", "must be from 0 to 4 but was '" + type + "'");
        };
    }
}
