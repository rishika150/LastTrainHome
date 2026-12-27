package com.lasttrainhome.transit;

import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * The walking time for every allowed change of train, by arrival platform and then departure
 * platform. A pair that is absent is not allowed.
 */
public record TransferRules(Map<String, Map<String, Walk>> walks) {

    /** An assumed walk comes from a default because nothing better is known. */
    public record Walk(int seconds, boolean assumed) {

        /** More than a day. It keeps mistakes in a feed or in the settings from overflowing a time. */
        private static final int LONGEST = 99_999;

        public Walk {
            if (seconds < 0 || seconds > LONGEST) {
                throw new IllegalArgumentException("A walk must take between 0 and " + LONGEST + " seconds, not " + seconds);
            }
        }
    }

    public TransferRules {
        walks = walks.entrySet().stream()
                .collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, entry -> Map.copyOf(entry.getValue())));
    }

    public Optional<Walk> walk(String fromPlatformId, String toPlatformId) {
        return Optional.ofNullable(walks.getOrDefault(fromPlatformId, Map.of()).get(toPlatformId));
    }
}
