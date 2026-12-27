package com.lasttrainhome.transit;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.TreeMap;

/**
 * Identifies an imported dataset, so that every result can say where it came from.
 *
 * @param checksum the SHA-256 of the archive
 * @param notes facts about the data that do not prevent its use
 */
public record DatasetInfo(DatasetSettings settings, Optional<String> feedVersion, String checksum,
        LocalDate coveredFrom, LocalDate coveredUntil, Instant importedAt, List<String> notes) {

    private static final int VERSION_LENGTH = 16;

    public DatasetInfo {
        notes = List.copyOf(notes);
    }

    /**
     * A short name for exactly this data and these settings. Importing the same archive again gives
     * the same version, but changing an assumption such as the walking time gives another.
     */
    public String version() {
        // Sorting the map matters, because its own order can differ between runs.
        String identity = String.join("\n", checksum, settings.mode().name(), settings.label(), settings.source(),
                settings.permission(), new TreeMap<>(settings.reviewedWalkingSeconds()).toString(),
                settings.assumedWalkingSeconds().toString());
        return GtfsArchive.sha256(identity.getBytes(StandardCharsets.UTF_8)).substring(0, VERSION_LENGTH);
    }
}
