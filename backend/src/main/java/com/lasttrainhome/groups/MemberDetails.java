package com.lasttrainhome.groups;

import com.lasttrainhome.planning.Participant;
import java.time.LocalTime;

/**
 * What a member tells the group. Times are minutes from midnight in Asia/Kolkata on the travel date,
 * so a deadline of 1530 is 01:30 the next morning.
 */
public record MemberDetails(String name, String originStationId, String homeStationId,
        int availableFromMinute, int homeByMinute, int maxChanges) {

    private static final int MINUTES_PER_DAY = 24 * 60;

    public MemberDetails {
        if (homeByMinute <= availableFromMinute) {
            throw GroupProblem.invalid("homeBy",
                    "must be later than availableFrom. If it is on the next day, set homeByNextDay to true");
        }
        if (homeByMinute - availableFromMinute > MINUTES_PER_DAY) {
            throw GroupProblem.invalid("homeBy", "must be within 24 hours of availableFrom");
        }
        if (maxChanges < 0 || maxChanges > 3) {
            throw GroupProblem.invalid("maxChanges", "must be between 0 and 3");
        }
    }

    public static MemberDetails of(String name, String originStationId, String homeStationId,
            LocalTime availableFrom, LocalTime homeBy, boolean homeByNextDay, int maxChanges) {
        return new MemberDetails(name.strip(), originStationId, homeStationId, minute(availableFrom),
                minute(homeBy) + (homeByNextDay ? MINUTES_PER_DAY : 0), maxChanges);
    }

    public LocalTime availableFrom() {
        return LocalTime.of(availableFromMinute / 60, availableFromMinute % 60);
    }

    public LocalTime homeBy() {
        return LocalTime.of(homeByMinute / 60 % 24, homeByMinute % 60);
    }

    public boolean homeByNextDay() {
        return homeByMinute >= MINUTES_PER_DAY;
    }

    /** The planner is given an ID instead of the name, so names stay out of everything it produces. */
    Participant toParticipant(String id) {
        return new Participant(id, originStationId, homeStationId, availableFromMinute * 60, homeByMinute * 60, maxChanges);
    }

    private static int minute(LocalTime time) {
        return time.getHour() * 60 + time.getMinute();
    }
}
