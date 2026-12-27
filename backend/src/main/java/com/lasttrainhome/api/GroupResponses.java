package com.lasttrainhome.api;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.lasttrainhome.groups.GroupService;
import com.lasttrainhome.groups.GroupView;
import com.lasttrainhome.groups.MemberDetails;
import com.lasttrainhome.groups.Role;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

/** The bodies that the group endpoints return. */
final class GroupResponses {

    private GroupResponses() {
    }

    record Group(
            UUID id,
            @Schema(example = "2027-01-15") LocalDate travelDate,
            @Schema(example = "75") int minimumMinutes,
            @Schema(example = "2") int bufferMinutes,
            @Schema(description = "A closed group can be read and planned, but not changed") boolean closed,
            @Schema(description = "Goes up with every change. Send it in If-Match when changing something", example = "4") long revision,
            Instant expiresAt,
            @Schema(description = "All local times in the group use this zone", example = "Asia/Kolkata") String timeZone,
            You you,
            List<Member> members) {

        static Group of(GroupView view) {
            return new Group(view.id(), view.settings().travelDate(), view.settings().minimumMinutes(),
                    view.settings().bufferMinutes(), view.closed(), view.revision(), view.expiresAt(),
                    LocalTimes.ZONE.getId(), new You(view.role(), view.memberId()),
                    view.members().stream().map(Member::of).toList());
        }
    }

    record You(Role role, @Schema(description = "Missing for a host who has not joined", nullable = true) UUID memberId) {
    }

    record Member(
            UUID id,
            @Schema(example = "Asha") String name,
            @Schema(example = "WEST") String originStationId,
            @Schema(example = "NORTH") String homeStationId,
            @Schema(type = "string", example = "18:00") @JsonFormat(pattern = "HH:mm") LocalTime availableFrom,
            @Schema(type = "string", example = "20:45") @JsonFormat(pattern = "HH:mm") LocalTime homeBy,
            @Schema(example = "false") boolean homeByNextDay,
            @Schema(example = "2") int maxChanges) {

        static Member of(GroupView.Member member) {
            MemberDetails details = member.details();
            return new Member(member.id(), details.name(), details.originStationId(), details.homeStationId(),
                    details.availableFrom(), details.homeBy(), details.homeByNextDay(), details.maxChanges());
        }
    }

    record CreatedGroup(
            Group group,
            @Schema(description = "Anyone with this link can join. It is shown only now, because only its hash is stored",
                    example = "https://example.com/join#0190f5fe-7c1a-7d3e-9a51-1f0c2f1b7a11.4Jk0m3cQYp1nXw7s-Vb2tE9rLh6uZaDfGiKoTyRxNqM")
            String invitationUrl) {
    }

    record Invitation(String invitationUrl) {
    }

    @Schema(description = "What someone sees before joining. It does not name the members")
    record InvitationPreview(
            @Schema(example = "2027-01-15") LocalDate travelDate,
            @Schema(example = "75") int minimumMinutes,
            @Schema(example = "2") int bufferMinutes,
            @Schema(example = "6") int placesLeft,
            Instant expiresAt,
            @Schema(description = "What other members will be able to see")
            String visibility) {

        static InvitationPreview of(GroupService.Preview preview) {
            return new InvitationPreview(preview.settings().travelDate(), preview.settings().minimumMinutes(),
                    preview.settings().bufferMinutes(), preview.placesLeft(), preview.expiresAt(),
                    "Everyone in the group can see your nickname, stations, times, change limit and planned journeys");
        }
    }
}
