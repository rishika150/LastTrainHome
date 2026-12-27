package com.lasttrainhome.timetable;

import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.stereotype.Component;

@Component
class TimetableHealthIndicator implements HealthIndicator {

    private final Timetables timetables;

    TimetableHealthIndicator(Timetables timetables) {
        this.timetables = timetables;
    }

    @Override
    public Health health() {
        return timetables.find()
                .map(snapshot -> Health.up().withDetail("version", snapshot.dataset().version()).build())
                .orElseGet(() -> Health.down().withDetail("problem", "no timetable has been imported").build());
    }
}
