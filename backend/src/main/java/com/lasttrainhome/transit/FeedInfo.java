package com.lasttrainhome.transit;

import java.time.LocalDate;
import java.util.Optional;

/**
 * What a feed says about itself. The dates bound the period in which its publisher calls the
 * schedule complete and reliable. Any of these may be missing.
 */
public record FeedInfo(Optional<String> version, Optional<LocalDate> start, Optional<LocalDate> end) {

    public static final FeedInfo NONE = new FeedInfo(Optional.empty(), Optional.empty(), Optional.empty());

    boolean hasDates() {
        return start.isPresent() || end.isPresent();
    }
}
