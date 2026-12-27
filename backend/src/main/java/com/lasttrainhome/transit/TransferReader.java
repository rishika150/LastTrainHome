package com.lasttrainhome.transit;

import static com.lasttrainhome.transit.GtfsTable.requiredId;
import static com.lasttrainhome.transit.GtfsTable.rows;

import com.lasttrainhome.transit.TransferRules.Walk;
import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.stream.Collectors;
import java.util.zip.ZipFile;
import org.apache.commons.csv.CSVRecord;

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
    private final WalkingDefaults defaults;

    /** Minimum seconds by origin and destination ID. An empty value means the change is not allowed. */
    private final Map<String, Map<String, OptionalInt>> published = new HashMap<>();

    TransferReader(Map<String, String> stationByPlatform, WalkingDefaults defaults) {
        this.stationByPlatform = stationByPlatform;
        this.platformsByStation = stationByPlatform.keySet().stream().collect(Collectors.groupingBy(stationByPlatform::get));
        this.defaults = defaults;
    }

    TransferRules read(ZipFile zip) throws IOException {
        for (String stationId : defaults.reviewedSecondsByStation().keySet()) {
            requireKnown(stationId, platformsByStation.containsKey(stationId));
        }
        if (zip.getEntry("transfers.txt") != null) {
            for (CSVRecord row : rows(zip, "transfers.txt")) {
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

    private void readRule(CSVRecord row) {
        String from = requiredId(row, "from_stop_id");
        String to = requiredId(row, "to_stop_id");
        requireSupportedPair(from, to);
        for (String column : ROUTE_OR_TRIP_COLUMNS) {
            if (row.isSet(column) && !row.get(column).isEmpty()) {
                throw new IllegalArgumentException("Transfer rules for particular routes or trips are not supported: "
                        + column + " " + row.get(column));
            }
        }
        String type = row.get("transfer_type");
        OptionalInt minimum = switch (type) {
            case "2" -> OptionalInt.of(minimumSeconds(row, from, to));
            case "3" -> OptionalInt.empty();
            // A recommended transfer point says nothing about how long the walk takes.
            case "", "0" -> null;
            default -> throw new IllegalArgumentException(
                    "transfer_type " + type + " is not supported, from " + from + " to " + to);
        };
        if (minimum != null && published.computeIfAbsent(from, key -> new HashMap<>()).put(to, minimum) != null) {
            throw new IllegalArgumentException("Two transfer rules from " + from + " to " + to);
        }
    }

    /** Rules may join two platforms of one station, or name the station itself on both sides. */
    private void requireSupportedPair(String from, String to) {
        for (String id : List.of(from, to)) {
            requireKnown(id, stationByPlatform.containsKey(id) || platformsByStation.containsKey(id));
        }
        String fromStation = stationByPlatform.getOrDefault(from, from);
        String toStation = stationByPlatform.getOrDefault(to, to);
        if (!fromStation.equals(toStation)) {
            throw new IllegalArgumentException("Transfers between stations are not supported: " + from + " to " + to);
        }
        if (stationByPlatform.containsKey(from) != stationByPlatform.containsKey(to)) {
            throw new IllegalArgumentException(
                    "A transfer rule must join two platforms or name the station twice: " + from + " to " + to);
        }
    }

    private static int minimumSeconds(CSVRecord row, String from, String to) {
        String text = row.isSet("min_transfer_time") ? row.get("min_transfer_time") : "";
        if (!text.matches("\\d{1,5}")) {
            throw new IllegalArgumentException(
                    "min_transfer_time must be whole seconds but was '" + text + "', from " + from + " to " + to);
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
        Integer reviewed = defaults.reviewedSecondsByStation().get(station);
        if (reviewed != null) {
            return Optional.of(new Walk(reviewed, false));
        }
        int assumed = defaults.assumedSeconds().orElseThrow(() ->
                new IllegalArgumentException("No walking time from " + from + " to " + to + " at station " + station));
        return Optional.of(new Walk(assumed, true));
    }

    private static void requireKnown(String id, boolean known) {
        if (!known) {
            throw new IllegalArgumentException("Unknown stop or station " + id + " in transfer rules");
        }
    }
}
