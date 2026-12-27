package com.lasttrainhome.api;

import com.lasttrainhome.groups.GroupView;
import com.lasttrainhome.groups.PlanningService;
import com.lasttrainhome.planning.Itinerary;
import com.lasttrainhome.planning.Meeting;
import com.lasttrainhome.planning.MeetingResult;
import com.lasttrainhome.planning.Obstacle;
import com.lasttrainhome.planning.Suggestion;
import com.lasttrainhome.routing.Change;
import com.lasttrainhome.routing.Journey;
import com.lasttrainhome.routing.Ride;
import com.lasttrainhome.transit.Route;
import com.lasttrainhome.transit.Station;
import com.lasttrainhome.transit.Trip;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

@Schema(description = "The best meetings, or the reason there are none. Both are normal answers to a valid request")
record PlanResponse(
        @Schema(description = "The group's revision that was planned. If the group has a newer one, plan again", example = "4")
        long revision,
        DatasetResponse dataset,
        @Schema(example = "2027-01-15") LocalDate travelDate,
        @Schema(example = "FOUND") MeetingResult.Outcome outcome,
        @Schema(description = "False when someone's time window reaches a date without a timetable, so the answer is not final")
        boolean complete,
        @Schema(description = "Always show these") List<Warning> warnings,
        @Schema(description = "At most three, best first") List<Recommendation> recommendations,
        @Schema(description = "Present only when there are no recommendations", nullable = true) NoMeeting noMeeting) {

    enum WarningCode {
        SIMULATION,
        ASSUMED_WALKING_TIMES,
        INCOMPLETE_COVERAGE
    }

    record Warning(WarningCode code, String message) {
    }

    record StationRef(@Schema(example = "PARK") String id, @Schema(example = "Park") String name) {
    }

    record Recommendation(
            @Schema(example = "1") int rank,
            StationRef station,
            @Schema(example = "2027-01-15T18:30:00+05:30") OffsetDateTime start,
            @Schema(example = "2027-01-15T20:00:00+05:30") OffsetDateTime end,
            @Schema(example = "5400") int durationSeconds,
            @Schema(description = "The members whose arrival decides the start") List<UUID> startSetBy,
            @Schema(description = "The members whose train home decides the end") List<UUID> endSetBy,
            @Schema(description = "The most time that any one member loses to travelling and waiting", example = "3900")
            int longestReservedSeconds,
            @Schema(example = "0") int totalChanges,
            List<MemberItinerary> itineraries) {
    }

    record MemberItinerary(
            UUID memberId,
            @Schema(example = "Asha") String name,
            @Schema(description = "The part of the member's time that is not available at the meeting. It is longer than the journeys",
                    example = "3900") int reservedSeconds,
            JourneyDetails outbound,
            JourneyDetails homeward,
            @Schema(description = "What happens if each connecting train home is missed") List<Missed> missedConnections) {
    }

    @Schema(description = "One journey. It has no rides when the member is already there")
    record JourneyDetails(
            StationRef from,
            StationRef to,
            @Schema(example = "2027-01-15T18:05:00+05:30") OffsetDateTime departure,
            @Schema(example = "2027-01-15T18:20:00+05:30") OffsetDateTime arrival,
            @Schema(example = "900") int durationSeconds,
            @Schema(example = "0") int walkingSeconds,
            @Schema(example = "0") int waitingSeconds,
            List<RideDetails> rides,
            @Schema(description = "One between each pair of rides") List<ChangeDetails> changes) {
    }

    record RideDetails(
            @Schema(example = "WEST_PARK_1805") String tripId,
            Line line,
            @Schema(description = "Where the train ends, which can be after the member gets off") StationRef towards,
            @Schema(description = "The day this train belongs to, which can be the day before it is used", example = "2027-01-15")
            LocalDate serviceDate,
            @Schema(description = "Every stop from boarding to getting off") List<Stop> stops) {
    }

    record Line(
            @Schema(example = "WEST_PARK") String id,
            @Schema(example = "West to Park") String name,
            @Schema(description = "Six hexadecimal digits, or missing if the timetable has none", example = "C8553D", nullable = true)
            String color) {
    }

    record Stop(
            StationRef station,
            @Schema(description = "The platform as signs show it, or missing if the timetable has none", example = "2", nullable = true)
            String platform,
            OffsetDateTime arrival,
            OffsetDateTime departure) {
    }

    record ChangeDetails(
            StationRef station,
            @Schema(example = "180") int walkingSeconds,
            @Schema(description = "Everything apart from walking, including the group's buffer", example = "420") int waitingSeconds,
            @Schema(description = "Whether the walking time is an assumption") boolean walkAssumed) {
    }

    record Missed(
            StationRef station,
            @Schema(example = "PARK_NORTH_2000") String missedTripId,
            OffsetDateTime missedDeparture,
            @Schema(description = "The earliest way home from there, or missing when the deadline would be missed", nullable = true)
            JourneyDetails fallback) {
    }

    record NoMeeting(
            @Schema(description = "The station with the most shared time, if everyone can use one. Its end can be before its start",
                    nullable = true) Recommendation closest,
            @Schema(description = "How much longer the closest meeting would have to be", example = "300", nullable = true)
            Integer shortfallSeconds,
            @Schema(description = "Each member without whom the others would share a station") List<UUID> blockedBy,
            @Schema(description = "At most two small changes. Each was checked by planning again") List<SuggestedChange> suggestions) {
    }

    record SuggestedChange(
            UUID memberId,
            @Schema(example = "HOME_LATER") Suggestion.Constraint change,
            @Schema(example = "2027-01-15T20:45:00+05:30") OffsetDateTime original,
            @Schema(example = "2027-01-15T20:50:00+05:30") OffsetDateTime suggested,
            StationRef station,
            OffsetDateTime start,
            OffsetDateTime end,
            @Schema(example = "6000") int durationSeconds) {
    }

    static PlanResponse of(PlanningService.Plan plan) {
        return new Mapper(plan).response();
    }

    /** Adds station names, member names and exact times to the planner's result. */
    private static final class Mapper {

        private final PlanningService.Plan plan;
        private final LocalDate date;
        private final Map<String, Station> stations;
        private final Map<String, Trip> trips;
        private final Map<String, String> memberNames;

        Mapper(PlanningService.Plan plan) {
            this.plan = plan;
            date = plan.group().settings().travelDate();
            stations = plan.snapshot().timetable().stations().stream().collect(Collectors.toMap(Station::id, station -> station));
            trips = plan.snapshot().timetable().trips().stream().collect(Collectors.toMap(Trip::id, trip -> trip));
            memberNames = plan.group().members().stream()
                    .collect(Collectors.toMap(member -> member.id().toString(), member -> member.details().name()));
        }

        PlanResponse response() {
            MeetingResult result = plan.result();
            List<Recommendation> recommendations = IntStream.range(0, result.meetings().size())
                    .mapToObj(index -> recommendation(index + 1, result.meetings().get(index))).toList();
            return new PlanResponse(plan.group().revision(), DatasetResponse.of(result.dataset()), date, result.outcome(),
                    result.complete(), warnings(result), recommendations, result.obstacle().map(this::noMeeting).orElse(null));
        }

        private List<Warning> warnings(MeetingResult result) {
            List<Warning> warnings = new ArrayList<>();
            DatasetResponse dataset = DatasetResponse.of(result.dataset());
            if (dataset.simulation()) {
                warnings.add(new Warning(WarningCode.SIMULATION, dataset.label() + ". Do not use it to travel"));
            }
            if (dataset.assumedWalkingSeconds() != null) {
                warnings.add(new Warning(WarningCode.ASSUMED_WALKING_TIMES, "Where no walking time between trains is known, "
                        + dataset.assumedWalkingSeconds() + " seconds are assumed"));
            }
            if (!result.complete()) {
                warnings.add(new Warning(WarningCode.INCOMPLETE_COVERAGE,
                        "The timetable does not cover everyone's whole time, so there may be better options"));
            }
            return warnings;
        }

        private Recommendation recommendation(int rank, Meeting meeting) {
            return new Recommendation(rank, station(meeting.station().id()), at(meeting.start()), at(meeting.end()),
                    meeting.durationSeconds(), ids(meeting.startSetBy()), ids(meeting.endSetBy()),
                    meeting.longestReservedSeconds(), meeting.totalChanges(),
                    meeting.itineraries().stream().map(this::itinerary).toList());
        }

        private MemberItinerary itinerary(Itinerary itinerary) {
            String id = itinerary.participant().name();
            return new MemberItinerary(UUID.fromString(id), memberNames.get(id), itinerary.reservedSeconds(),
                    journey(itinerary.outbound()), journey(itinerary.homeward()),
                    itinerary.missedConnections().stream().map(missed -> new Missed(station(missed.stationId()),
                            missed.missed().tripId(), at(missed.missed().boarding().departure()),
                            missed.fallback().map(this::journey).orElse(null))).toList());
        }

        private JourneyDetails journey(Journey journey) {
            return new JourneyDetails(station(journey.originId()), station(journey.destinationId()), at(journey.departure()),
                    at(journey.arrival()), journey.durationSeconds(), journey.walkingSeconds(), journey.waitingSeconds(),
                    journey.rides().stream().map(this::ride).toList(), journey.changes().stream().map(this::change).toList());
        }

        private RideDetails ride(Ride ride) {
            Trip trip = trips.get(ride.tripId());
            Route route = trip.route();
            return new RideDetails(ride.tripId(), new Line(route.id(), route.name(), route.color().orElse(null)),
                    station(trip.stopTimes().getLast().stationId()), ride.serviceDate(), ride.stops().stream()
                    .map(stop -> new Stop(station(stop.stationId()), stations.get(stop.stationId()).platforms().get(stop.platformId()),
                            at(stop.arrival()), at(stop.departure()))).toList());
        }

        private ChangeDetails change(Change change) {
            return new ChangeDetails(station(change.stationId()), change.walkingSeconds(), change.waitingSeconds(), change.walkAssumed());
        }

        private NoMeeting noMeeting(Obstacle obstacle) {
            return new NoMeeting(obstacle.closest().map(meeting -> recommendation(1, meeting)).orElse(null),
                    obstacle.shortfallSeconds().isPresent() ? obstacle.shortfallSeconds().getAsInt() : null,
                    ids(obstacle.blockedBy()), obstacle.suggestions().stream().map(this::suggestion).toList());
        }

        private SuggestedChange suggestion(Suggestion suggestion) {
            return new SuggestedChange(UUID.fromString(suggestion.participant()), suggestion.constraint(),
                    at(suggestion.originalTime()), at(suggestion.suggestedTime()), station(suggestion.station().id()),
                    at(suggestion.start()), at(suggestion.end()), suggestion.durationSeconds());
        }

        private StationRef station(String id) {
            return new StationRef(id, stations.get(id).name());
        }

        private OffsetDateTime at(int seconds) {
            return LocalTimes.at(date, seconds);
        }

        private static List<UUID> ids(List<String> members) {
            return members.stream().map(UUID::fromString).toList();
        }
    }
}
