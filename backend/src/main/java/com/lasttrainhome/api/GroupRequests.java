package com.lasttrainhome.api;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.lasttrainhome.groups.GroupSettings;
import com.lasttrainhome.groups.MemberDetails;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.LocalTime;

/** The bodies that the group endpoints accept. */
final class GroupRequests {

    private static final int DEFAULT_BUFFER_MINUTES = 2;
    private static final int DEFAULT_MAX_CHANGES = 2;

    private GroupRequests() {
    }

    @Schema(description = "What the host decides for the whole group")
    record Settings(
            @Schema(example = "2027-01-15") @NotNull LocalDate travelDate,
            @Schema(description = "The shortest useful meeting", example = "75") @NotNull @Min(1) @Max(720) Integer minimumMinutes,
            @Schema(description = "Extra time for every change of train", example = "2", defaultValue = "2")
            @Min(0) @Max(10) Integer bufferMinutes) {

        GroupSettings toSettings() {
            return new GroupSettings(travelDate, minimumMinutes, bufferMinutes == null ? DEFAULT_BUFFER_MINUTES : bufferMinutes);
        }
    }

    @Schema(description = "One person's journey needs. Everyone in the group can see these")
    record Member(
            @Schema(description = "A nickname, different from others in the group", example = "Asha")
            @NotBlank @Size(max = 40) @Pattern(regexp = "[^\\p{Cntrl}]*", message = "must not contain control characters") String name,
            @Schema(example = "WEST") @NotBlank @Size(max = 100) String originStationId,
            @Schema(description = "The origin if left out", example = "NORTH") @Size(min = 1, max = 100) String homeStationId,
            @Schema(description = "Local time on the travel date", type = "string", example = "18:00")
            @JsonFormat(pattern = "HH:mm") @NotNull LocalTime availableFrom,
            @Schema(description = "Local time at the home station", type = "string", example = "20:45")
            @JsonFormat(pattern = "HH:mm") @NotNull LocalTime homeBy,
            @Schema(description = "Whether homeBy is on the day after the travel date", example = "false")
            @NotNull Boolean homeByNextDay,
            @Schema(description = "The most changes of train in each direction", example = "2", defaultValue = "2")
            @Min(0) @Max(3) Integer maxChanges) {

        MemberDetails toDetails() {
            return MemberDetails.of(name, originStationId, homeStationId == null ? originStationId : homeStationId,
                    availableFrom, homeBy, homeByNextDay, maxChanges == null ? DEFAULT_MAX_CHANGES : maxChanges);
        }
    }

    record Join(
            @Schema(description = "The part of the invitation link after the dot. A host who joins their own group leaves it out",
                    example = "4Jk0m3cQYp1nXw7s-Vb2tE9rLh6uZaDfGiKoTyRxNqM")
            @Size(max = 100) String invitation,
            @NotNull @Valid Member member) {
    }

    record Preview(
            @Schema(example = "4Jk0m3cQYp1nXw7s-Vb2tE9rLh6uZaDfGiKoTyRxNqM") @NotBlank @Size(max = 100) String invitation) {
    }
}
