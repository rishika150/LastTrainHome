package com.lasttrainhome.groups;

import com.lasttrainhome.groups.GroupProblem.Reason;
import com.lasttrainhome.planning.MeetingResult;
import com.lasttrainhome.planning.Participant;
import com.lasttrainhome.timetable.ActiveTimetable;
import com.lasttrainhome.timetable.Timetables;
import com.lasttrainhome.transit.TimetableSnapshot;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Plans a meeting for a group.
 *
 * <p>The group is read in one short transaction and checked again in another. The calculation runs
 * between them, without a transaction, on one timetable snapshot.
 */
@Service
public class PlanningService {

    private static final Logger LOG = LoggerFactory.getLogger(PlanningService.class);

    private final GroupService groups;
    private final Timetables timetables;
    private final MeterRegistry metrics;
    private final Semaphore plans;

    PlanningService(GroupService groups, Timetables timetables, MeterRegistry metrics, GroupProperties properties) {
        this.groups = groups;
        this.timetables = timetables;
        this.metrics = metrics;
        plans = new Semaphore(properties.simultaneousPlans());
    }

    /** A result together with exactly the group and timetable that it was calculated from. */
    public record Plan(GroupView group, TimetableSnapshot snapshot, MeetingResult result) {
    }

    public Plan plan(UUID groupId, String tokenHash) {
        GroupView group = groups.view(groupId, tokenHash);
        if (group.members().size() < 2) {
            throw new GroupProblem(Reason.TOO_FEW_MEMBERS, "At least two people must join before a meeting can be planned");
        }
        if (!plans.tryAcquire()) {
            throw new GroupProblem(Reason.PLANNER_BUSY, "Too many meetings are being planned at the moment. Try again shortly");
        }
        Plan plan;
        try {
            plan = calculate(group, timetables.active());
        } finally {
            plans.release();
        }
        groups.requireUnchanged(groupId, tokenHash, group.revision());
        return plan;
    }

    private Plan calculate(GroupView group, ActiveTimetable active) {
        TimetableSnapshot snapshot = active.snapshot();
        for (GroupView.Member member : group.members()) {
            // A station can disappear when the timetable is replaced after someone has joined.
            if (!snapshot.timetable().hasStation(member.details().originStationId())
                    || !snapshot.timetable().hasStation(member.details().homeStationId())) {
                throw new GroupProblem(Reason.STATION_NOT_IN_TIMETABLE,
                        "The timetable has changed, and " + member.details().name() + " must choose a station again");
            }
        }
        List<Participant> people = group.members().stream()
                .map(member -> member.details().toParticipant(member.id().toString())).toList();
        GroupSettings settings = group.settings();
        long start = System.nanoTime();
        MeetingResult result = active.planner().findMeetings(
                settings.travelDate(), people, settings.minimumMinutes() * 60, settings.bufferMinutes() * 60);
        Duration taken = Duration.ofNanos(System.nanoTime() - start);

        metrics.timer("planning.duration", "outcome", result.outcome().name()).record(taken);
        LOG.atInfo().addKeyValue("outcome", result.outcome()).addKeyValue("people", people.size())
                .addKeyValue("durationMs", taken.toMillis()).addKeyValue("datasetVersion", snapshot.dataset().version())
                .addKeyValue("complete", result.complete()).log("Planned a meeting");
        return new Plan(group, snapshot, result);
    }
}
