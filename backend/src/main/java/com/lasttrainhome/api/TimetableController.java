package com.lasttrainhome.api;

import com.lasttrainhome.timetable.Timetables;
import com.lasttrainhome.transit.TimetableSnapshot;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Locale;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
@Tag(name = "Timetable")
class TimetableController {

    private final Timetables timetables;

    TimetableController(Timetables timetables) {
        this.timetables = timetables;
    }

    record Stations(
            @Schema(description = "The timetable these stations belong to") String datasetVersion,
            @Schema(description = "How many stations match, which can be more than are listed") int matches,
            List<PlanResponse.StationRef> stations) {
    }

    @GetMapping("/dataset")
    @Operation(summary = "Describe the timetable in use")
    DatasetResponse dataset() {
        return DatasetResponse.of(timetables.current().dataset());
    }

    @GetMapping("/stations")
    @Operation(summary = "Search for stations by name", description = "Lists them by name. Without a query it lists all, up to the limit")
    Stations stations(@RequestParam(defaultValue = "") @Size(max = 100) String query,
            @RequestParam(defaultValue = "50") @Min(1) @Max(500) int limit) {
        TimetableSnapshot snapshot = timetables.current();
        String wanted = query.strip().toLowerCase(Locale.ROOT);
        List<PlanResponse.StationRef> found = snapshot.timetable().stations().stream()
                .filter(station -> station.name().toLowerCase(Locale.ROOT).contains(wanted))
                .map(station -> new PlanResponse.StationRef(station.id(), station.name()))
                .sorted((a, b) -> a.name().equals(b.name()) ? a.id().compareTo(b.id()) : a.name().compareToIgnoreCase(b.name()))
                .toList();
        return new Stations(snapshot.dataset().version(), found.size(), found.stream().limit(limit).toList());
    }
}
