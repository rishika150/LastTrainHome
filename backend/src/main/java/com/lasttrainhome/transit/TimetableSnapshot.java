package com.lasttrainhome.transit;

import java.util.Objects;

/**
 * A validated timetable together with its identity. Nothing in it can change, so any number of
 * requests can share one snapshot, and a request that keeps using the same one sees one version.
 */
public record TimetableSnapshot(DatasetInfo dataset, Timetable timetable) {

    public TimetableSnapshot {
        Objects.requireNonNull(dataset);
        Objects.requireNonNull(timetable);
    }
}
