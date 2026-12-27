package com.lasttrainhome.timetable;

import com.lasttrainhome.transit.GtfsReader;
import com.lasttrainhome.transit.ImportException;
import com.lasttrainhome.transit.TimetableSnapshot;
import com.lasttrainhome.transit.TimetableStore;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Imports the configured timetable when the application starts and whenever an operator asks for it.
 *
 * <p>If the first import fails, the application still starts but reports that it is not ready. That
 * leaves the operator able to correct the file and import it again.
 */
@Component
public class Timetables {

    private static final Logger LOG = LoggerFactory.getLogger(Timetables.class);

    private final TimetableProperties properties;
    private final TimetableStore store = new TimetableStore();

    Timetables(TimetableProperties properties, MeterRegistry metrics) {
        this.properties = properties;
        Gauge.builder("timetable.available", () -> store.current().isPresent() ? 1 : 0).register(metrics);
        try {
            refresh();
        } catch (ImportException problem) {
            LOG.atError().addKeyValue("reason", problem.reason()).log("No timetable: {}", problem.getMessage());
        }
    }

    /** A request must call this once and keep the snapshot until it has finished. */
    public TimetableSnapshot current() {
        return store.current().orElseThrow(TimetableUnavailableException::new);
    }

    Optional<TimetableSnapshot> find() {
        return store.current();
    }

    /** Imports the configured file again. If that fails, the timetable in use does not change. */
    public TimetableSnapshot refresh() {
        TimetableSnapshot snapshot = store.refresh(() -> new GtfsReader(properties.settings()).read(properties.path()));
        LOG.atInfo().addKeyValue("datasetVersion", snapshot.dataset().version())
                .addKeyValue("mode", snapshot.dataset().settings().mode()).log("Timetable imported");
        return snapshot;
    }
}
