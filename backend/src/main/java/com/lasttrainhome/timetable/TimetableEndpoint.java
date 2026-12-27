package com.lasttrainhome.timetable;

import com.lasttrainhome.transit.ImportException;
import com.lasttrainhome.transit.TimetableSnapshot;
import java.util.Map;
import org.springframework.boot.actuate.endpoint.annotation.Endpoint;
import org.springframework.boot.actuate.endpoint.annotation.ReadOperation;
import org.springframework.boot.actuate.endpoint.annotation.WriteOperation;
import org.springframework.stereotype.Component;

/** Lets an operator look at the timetable and import it again. It is served only on the management port. */
@Component
@Endpoint(id = "timetable")
class TimetableEndpoint {

    private final Timetables timetables;

    TimetableEndpoint(Timetables timetables) {
        this.timetables = timetables;
    }

    @ReadOperation
    Map<String, Object> show() {
        return timetables.find().map(TimetableEndpoint::describe).orElse(Map.of("available", false));
    }

    @WriteOperation
    Map<String, Object> refresh() {
        try {
            return describe(timetables.refresh());
        } catch (ImportException | IllegalStateException problem) {
            return Map.of("refreshed", false, "problem", problem.getMessage());
        }
    }

    private static Map<String, Object> describe(TimetableSnapshot snapshot) {
        return Map.of("available", true, "version", snapshot.dataset().version(),
                "label", snapshot.dataset().settings().label(), "importedAt", snapshot.dataset().importedAt(),
                "notes", snapshot.dataset().notes());
    }
}
