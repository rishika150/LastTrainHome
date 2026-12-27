package com.lasttrainhome.transit;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * Holds the timetable in use, and replaces it in one step.
 *
 * <p>A request calls {@link #current()} once and keeps that snapshot until it has finished. A
 * replacement does not disturb it, and the old snapshot can be garbage collected afterwards.
 */
public final class TimetableStore {

    private final AtomicReference<TimetableSnapshot> current;
    private final AtomicBoolean refreshing = new AtomicBoolean();

    public TimetableStore(TimetableSnapshot initial) {
        current = new AtomicReference<>(Objects.requireNonNull(initial));
    }

    public TimetableSnapshot current() {
        return current.get();
    }

    /**
     * Imports a timetable and then makes it current. If the import fails, its exception is passed on
     * and the current timetable stays in use.
     *
     * <p>Only one refresh runs at a time. Another is refused instead of waiting, so an import that
     * started earlier can never replace the result of a later one.
     *
     * @throws IllegalStateException if a refresh is already running
     */
    public TimetableSnapshot refresh(Supplier<TimetableSnapshot> importer) {
        if (!refreshing.compareAndSet(false, true)) {
            throw new IllegalStateException("A timetable refresh is already running");
        }
        try {
            TimetableSnapshot next = Objects.requireNonNull(importer.get());
            current.set(next);
            return next;
        } finally {
            refreshing.set(false);
        }
    }
}
