package com.lasttrainhome.timetable;

import com.lasttrainhome.transit.DatasetSettings;
import java.nio.file.Path;
import java.util.Map;
import java.util.OptionalInt;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The timetable to import, and what the operator states about it.
 *
 * @param file a path, relative to the working directory if it is not absolute. It is not a Path here
 *     because Spring would then look for a relative one inside the application
 */
@ConfigurationProperties("timetable")
public record TimetableProperties(String file, DatasetSettings.Mode mode, String label, String source, String permission,
        Map<String, Integer> reviewedWalkingSeconds, Integer assumedWalkingSeconds) {

    Path path() {
        return Path.of(file);
    }

    DatasetSettings settings() {
        return new DatasetSettings(mode, label, source, permission == null ? "" : permission,
                reviewedWalkingSeconds == null ? Map.of() : reviewedWalkingSeconds,
                assumedWalkingSeconds == null ? OptionalInt.empty() : OptionalInt.of(assumedWalkingSeconds));
    }
}
