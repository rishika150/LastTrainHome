package com.lasttrainhome.api;

import com.lasttrainhome.transit.DatasetInfo;
import com.lasttrainhome.transit.DatasetSettings;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

@Schema(description = "The timetable that answers are based on")
record DatasetResponse(
        @Schema(description = "Identifies the data together with its settings", example = "5f0c1d9e7a3b2c44") String version,
        @Schema(example = "Simulation mode · Sample timetable") String label,
        @Schema(description = "Whether this is anything other than a checked, real timetable. Always show it") boolean simulation,
        @Schema(example = "Fictional timetable in this repository") String source,
        @Schema(example = "park-lake-8-trips", nullable = true) String feedVersion,
        @Schema(example = "2027-01-01") LocalDate coveredFrom,
        @Schema(example = "2027-12-31") LocalDate coveredUntil,
        Instant importedAt,
        @Schema(description = "The walking time used where none is known, or missing if none is assumed", example = "180", nullable = true)
        Integer assumedWalkingSeconds,
        List<String> notes) {

    static DatasetResponse of(DatasetInfo dataset) {
        DatasetSettings settings = dataset.settings();
        return new DatasetResponse(dataset.version(), settings.label(), settings.mode() == DatasetSettings.Mode.SIMULATION,
                settings.source(), dataset.feedVersion().orElse(null), dataset.coveredFrom(), dataset.coveredUntil(),
                dataset.importedAt(),
                settings.assumedWalkingSeconds().isPresent() ? settings.assumedWalkingSeconds().getAsInt() : null,
                dataset.notes());
    }
}
