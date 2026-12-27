package com.lasttrainhome.timetable;

import com.github.benmanes.caffeine.cache.stats.ConcurrentStatsCounter;
import com.github.benmanes.caffeine.cache.stats.StatsCounter;
import com.lasttrainhome.planning.MeetingPlanner;
import com.lasttrainhome.transit.GtfsReader;
import com.lasttrainhome.transit.ImportException;
import com.lasttrainhome.transit.TimetableSnapshot;
import com.lasttrainhome.transit.TimetableStore;
import io.micrometer.core.instrument.FunctionCounter;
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
    private final RouterCacheProperties cacheLimits;
    private final StatsCounter graphStatistics = new ConcurrentStatsCounter();
    private final StatsCounter searchStatistics = new ConcurrentStatsCounter();
    private final TimetableStore<ActiveTimetable> store = new TimetableStore<>();

    Timetables(TimetableProperties properties, RouterCacheProperties cacheLimits, MeterRegistry metrics) {
        this.properties = properties;
        this.cacheLimits = cacheLimits;
        measure("graph", graphStatistics, metrics);
        measure("search", searchStatistics, metrics);
        Gauge.builder("router.cache.size", () -> store.current().map(active -> active.cache().estimatedBytes()).orElse(0L))
                .baseUnit("bytes").register(metrics);
        Gauge.builder("timetable.available", () -> store.current().isPresent() ? 1 : 0).register(metrics);
        try {
            refresh();
        } catch (ImportException problem) {
            LOG.atError().addKeyValue("reason", problem.reason()).log("No timetable: {}", problem.getMessage());
        }
    }

    /** Plans that need the same trains or searches share them, for as long as this timetable is in use. */
    public ActiveTimetable active() {
        return store.current().orElseThrow(TimetableUnavailableException::new);
    }

    /** A request must call this once and keep the snapshot until it has finished. */
    public TimetableSnapshot current() {
        return active().snapshot();
    }

    Optional<TimetableSnapshot> find() {
        return store.current().map(ActiveTimetable::snapshot);
    }

    /** Imports the configured file again. If that fails, the timetable in use does not change. */
    public TimetableSnapshot refresh() {
        TimetableSnapshot snapshot = store.refresh(this::load).snapshot();
        LOG.atInfo().addKeyValue("datasetVersion", snapshot.dataset().version())
                .addKeyValue("mode", snapshot.dataset().settings().mode()).log("Timetable imported");
        return snapshot;
    }

    private ActiveTimetable load() {
        TimetableSnapshot snapshot = new GtfsReader(properties.settings()).read(properties.path());
        RouterCache cache = new RouterCache(snapshot.timetable(), cacheLimits, graphStatistics, searchStatistics);
        return new ActiveTimetable(snapshot, new MeetingPlanner(snapshot, cache), cache);
    }

    /** Counts continue when the timetable is replaced, although the cache then starts again. */
    private static void measure(String kind, StatsCounter statistics, MeterRegistry metrics) {
        FunctionCounter.builder("router.cache.requests", statistics, each -> each.snapshot().hitCount())
                .tags("cache", kind, "result", "hit").register(metrics);
        FunctionCounter.builder("router.cache.requests", statistics, each -> each.snapshot().missCount())
                .tags("cache", kind, "result", "miss").register(metrics);
        FunctionCounter.builder("router.cache.evictions", statistics, each -> each.snapshot().evictionCount())
                .tags("cache", kind).register(metrics);
    }
}
