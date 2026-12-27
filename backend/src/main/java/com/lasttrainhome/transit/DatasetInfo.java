package com.lasttrainhome.transit;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * Identifies an imported dataset, so that every result can say where it came from.
 *
 * @param checksum the SHA-256 of the archive
 * @param notes facts about the data that do not prevent its use
 */
public record DatasetInfo(DatasetSettings settings, Optional<String> feedVersion, String checksum,
        LocalDate coveredFrom, LocalDate coveredUntil, Instant importedAt, List<String> notes) {

    public DatasetInfo {
        notes = List.copyOf(notes);
    }
}
