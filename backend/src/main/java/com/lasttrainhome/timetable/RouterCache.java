package com.lasttrainhome.timetable;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Scheduler;
import com.github.benmanes.caffeine.cache.stats.StatsCounter;
import com.lasttrainhome.planning.RouterSource;
import com.lasttrainhome.routing.GraphRouter;
import com.lasttrainhome.routing.Journey;
import com.lasttrainhome.routing.JourneySearch;
import com.lasttrainhome.routing.Router;
import com.lasttrainhome.transit.Timetable;
import java.time.LocalDate;
import java.util.Optional;

/**
 * Keeps the graphs of one timetable, and the searches made on each of them, for later requests.
 *
 * <p>Every imported timetable has a cache of its own. So nothing from an old timetable can be used
 * with a new one, and the whole cache is garbage collected together with its timetable.
 *
 * <p>Searches belong to their graph and disappear with it. They are found by station, time window,
 * direction and limit on changes, and hold only stations and trains, never people or groups.
 * Everything kept is immutable. When several requests need the same thing at once, one makes it and
 * the others wait for it.
 */
public final class RouterCache implements RouterSource {

    /** Four in the morning after the travel date, when the next day's trains have usually not started. */
    private static final int EARLY_MORNING = 28 * 60 * 60;
    /** A window can start just before midnight and last a day. */
    private static final int WHOLE_NEXT_DAY = 2 * Timetable.SECONDS_PER_DAY + 30 * 60;

    private final Timetable timetable;
    private final RouterCacheProperties limits;
    private final StatsCounter searchStatistics;
    private final Cache<GraphKey, CachedRouter> routers;

    RouterCache(Timetable timetable, RouterCacheProperties limits, StatsCounter graphStatistics, StatsCounter searchStatistics) {
        this.timetable = timetable;
        this.limits = limits;
        this.searchStatistics = searchStatistics;
        routers = Caffeine.newBuilder()
                .maximumWeight(limits.maxSize().toKilobytes())
                // The searches are counted in full from the start, because they are added later.
                .weigher((GraphKey key, CachedRouter router) ->
                        kilobytes(router.graph.estimatedBytes()) + kilobytes(limits.searchesPerGraph().toBytes()))
                .expireAfterAccess(limits.idle())
                .scheduler(Scheduler.systemScheduler())
                .recordStats(() -> graphStatistics)
                .build();
    }

    @Override
    public Router routerFor(LocalDate travelDate, int bufferSeconds, int until) {
        // Nearly every group shares the smaller graph. An exact time would give each its own.
        return routers.get(new GraphKey(travelDate, bufferSeconds, until <= EARLY_MORNING ? EARLY_MORNING : WHOLE_NEXT_DAY),
                key -> new CachedRouter(new GraphRouter(timetable, key.travelDate(), key.bufferSeconds(), key.until())));
    }

    /** The estimated memory in use now. */
    long estimatedBytes() {
        return routers.asMap().values().stream()
                .mapToLong(router -> router.graph.estimatedBytes() + 1024L * router.searches.policy().eviction()
                        .orElseThrow().weightedSize().orElse(0))
                .sum();
    }

    private static int kilobytes(long bytes) {
        return Math.toIntExact(bytes / 1024 + 1);
    }

    private record GraphKey(LocalDate travelDate, int bufferSeconds, int until) {
    }

    private record SearchKey(boolean homewards, String stationId, int from, int until, int maxChanges) {
    }

    private final class CachedRouter implements Router {

        private final GraphRouter graph;
        private final Cache<SearchKey, JourneySearch> searches = Caffeine.newBuilder()
                .maximumWeight(limits.searchesPerGraph().toKilobytes())
                .weigher((SearchKey key, JourneySearch search) -> kilobytes(search.estimatedBytes()))
                .expireAfterAccess(limits.idle())
                .recordStats(() -> searchStatistics)
                .build();

        CachedRouter(GraphRouter graph) {
            this.graph = graph;
        }

        @Override
        public JourneySearch earliestArrivals(String originId, int from, int until, int maxChanges) {
            return searches.get(new SearchKey(false, originId, from, until, maxChanges),
                    key -> graph.earliestArrivals(originId, from, until, maxChanges));
        }

        @Override
        public JourneySearch latestDepartures(String homeId, int from, int until, int maxChanges) {
            return searches.get(new SearchKey(true, homeId, from, until, maxChanges),
                    key -> graph.latestDepartures(homeId, from, until, maxChanges));
        }

        /** Rarely the same twice and quick to find, because it looks for only one station. */
        @Override
        public Optional<Journey> afterMissing(Journey journey, int change, int until, int maxChanges) {
            return graph.afterMissing(journey, change, until, maxChanges);
        }
    }
}
