package com.lasttrainhome.transit;

import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * Holds the timetable in use, and replaces it in one step.
 *
 * <p>It starts empty, and stays empty until an import succeeds.
 *
 * <p>A request calls {@link #current()} once and keeps that snapshot until it has finished. A
 * replacement does not disturb it, and the old snapshot can be garbage collected afterwards.
 *
 * @param <T> the timetable, together with anything that has to be replaced at the same moment
 */
public final class TimetableStore<T> {

    private final AtomicReference<T> current = new AtomicReference<>();
    private final AtomicBoolean refreshing = new AtomicBoolean();

    public Optional<T> current() {
        return Optional.ofNullable(current.get());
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
    public T refresh(Supplier<T> importer) {
        if (!refreshing.compareAndSet(false, true)) {
            throw new IllegalStateException("A timetable refresh is already running");
        }
        try {
            T next = Objects.requireNonNull(importer.get());
            current.set(next);
            return next;
        } finally {
            refreshing.set(false);
        }
    }
}
