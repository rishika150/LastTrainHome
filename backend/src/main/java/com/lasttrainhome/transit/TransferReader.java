package com.lasttrainhome.transit;

import com.lasttrainhome.transit.ImportException.Reason;
import com.lasttrainhome.transit.TransferRules.Walk;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.stream.Collectors;

/**
 * Decides the walking time between every two platforms of a station.
 *
 * <p>A published rule for the two platforms comes first, then a published rule for the whole
 * station, a reviewed time for the station and finally an assumed time.
 */
final class TransferReader {

    private static final List<String> ROUTE_OR_TRIP_COLUMNS =
            List.of("from_route_id", "to_route_id", "from_trip_id", "to_trip_id");

    private final Map<String, String> stationByPlatform;
    private final Map<String, List<String>> platformsByStation;
    private final DatasetSettings settings;

    /** Minimum seconds by origin and destination ID. An empty value means the change is not allowed. */
    private final Map<String, Map<String, OptionalInt>> published = new HashMap<>();

    TransferReader(Map<String, String> stationByPlatform, DatasetSettings settings) {
        this.stationByPlatform = stationByPlatform;
        this.platformsByStation = stationByPlatform.keySet().stream().collect(Collectors.groupingBy(stationByPlatform::get));
        this.settings = settings;
    }

    TransferRules read(GtfsArchive archive) {
        for (String stationId : settings.reviewedWalkingSeconds().keySet()) {
            if (!platformsByStation.containsKey(stationId)) {
                throw new ImportException(Reason.INVALID_DATA,
                        "A reviewed walking time is given for " + stationId + ", which is not a station with trains");
            }
        }
        if (archive.contains("transfers.txt")) {
            for (GtfsRow row : archive.rows("transfers.txt", "from_stop_id", "to_stop_id", "transfer_type")) {
                readRule(row);
            }
        }

        Map<String, Map<String, Walk>> walks = new HashMap<>();
        platformsByStation.forEach((station, platforms) -> {
            for (String from : platforms) {
                for (String to : platforms) {
                    walk(from, to, station).ifPresent(
                            walk -> walks.computeIfAbsent(from, key -> new HashMap<>()).put(to, walk));
                }
            }
        });
        return new TransferRules(walks);
    }

    private void readRule(GtfsRow row) {
        String from = row.required("from_stop_id");
        String to = row.required("to_stop_id");
        requireSupportedPair(row, from, to);
        for (String column : ROUTE_OR_TRIP_COLUMNS) {
            if (!row.optional(column).isEmpty()) {
                throw row.unsupported(column, "rules for particular routes or trips are not supported");
            }
        }
        String type = row.optional("transfer_type");
        OptionalInt minimum = switch (type) {
            case "2" -> OptionalInt.of(minimumSeconds(row));
            case "3" -> OptionalInt.empty();
            // A recommended transfer point says nothing about how long the walk takes.
            case "", "0" -> null;
            case "1", "4", "5" -> throw row.unsupported("transfer_type",
                    type + " is not supported (only 0, 2 and 3 are)");
            default -> throw row.invalid("transfer_type", "must be from 0 to 5 but was '" + type + "'");
        };
        if (minimum != null && published.computeIfAbsent(from, key -> new HashMap<>()).put(to, minimum) != null) {
            throw row.invalid("to_stop_id", "there is already a rule from " + from + " to " + to);
        }
    }

    /** Rules may join two platforms of one station, or name the station itself on both sides. */
    private void requireSupportedPair(GtfsRow row, String from, String to) {
        requireKnown(row, "from_stop_id", from);
        requireKnown(row, "to_stop_id", to);
        String fromStation = stationByPlatform.getOrDefault(from, from);
        String toStation = stationByPlatform.getOrDefault(to, to);
        if (!fromStation.equals(toStation)) {
            throw row.unsupported("to_stop_id", to + " is at a different station from " + from);
        }
        if (stationByPlatform.containsKey(from) != stationByPlatform.containsKey(to)) {
            throw row.unsupported("to_stop_id", "a rule must join two platforms or name the station twice");
        }
    }

    private void requireKnown(GtfsRow row, String column, String id) {
        if (!stationByPlatform.containsKey(id) && !platformsByStation.containsKey(id)) {
            throw row.invalid(column, id + " is not a platform, or a station with platforms, in stops.txt");
        }
    }

    private static int minimumSeconds(GtfsRow row) {
        String text = row.required("min_transfer_time");
        if (!text.matches("\\d{1,5}")) {
            throw row.invalid("min_transfer_time", "must be whole seconds but was '" + text + "'");
        }
        return Integer.parseInt(text);
    }

    /** Empty when the change is not allowed. */
    private Optional<Walk> walk(String from, String to, String station) {
        OptionalInt rule = published.getOrDefault(from, Map.of()).get(to);
        if (rule == null) {
            rule = published.getOrDefault(station, Map.of()).get(station);
        }
        if (rule != null) {
            return rule.isPresent() ? Optional.of(new Walk(rule.getAsInt(), false)) : Optional.empty();
        }
        Integer reviewed = settings.reviewedWalkingSeconds().get(station);
        if (reviewed != null) {
            return Optional.of(new Walk(reviewed, false));
        }
        int assumed = settings.assumedWalkingSeconds().orElseThrow(() -> new ImportException(Reason.UNSUPPORTED,
                "No walking time from " + from + " to " + to + " at station " + station
                        + ". Publish one in transfers.txt or supply a reviewed time for the station"));
        return Optional.of(new Walk(assumed, true));
    }
}
