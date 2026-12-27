package com.lasttrainhome.api;

import com.lasttrainhome.groups.GroupProblem;
import com.lasttrainhome.groups.GroupService;
import com.lasttrainhome.groups.GroupView;
import com.lasttrainhome.groups.PlanningService;
import com.lasttrainhome.security.GroupCookie;
import com.lasttrainhome.security.WebProperties;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.net.URI;
import java.security.Principal;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The person asking is known only by the hash of their credential, which is the name of the principal. */
@RestController
@RequestMapping("/api/groups")
@Tag(name = "Groups", description = "Every request that changes something needs the CSRF token from /api/csrf in the X-XSRF-TOKEN header")
@ApiResponse(responseCode = "400", description = "A value is missing or not valid. The fields property lists each one",
        content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
@ApiResponse(responseCode = "401", description = "No access to this group, or it does not exist",
        content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
@ApiResponse(responseCode = "403", description = "Not allowed for this person, or the CSRF token or invitation is wrong",
        content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
@ApiResponse(responseCode = "409", description = "The group was changed meanwhile (STALE_REVISION), or is closed, full or not ready",
        content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
@ApiResponse(responseCode = "410", description = "The group has expired",
        content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
@ApiResponse(responseCode = "413", description = "The body is larger than 16 kB",
        content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
@ApiResponse(responseCode = "428", description = "The change needs an If-Match header with the revision",
        content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
@ApiResponse(responseCode = "429", description = "Too many requests. Retry-After says how many seconds to wait",
        content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
@ApiResponse(responseCode = "503", description = "The planner is busy, or the timetable or the database is not available. Try again shortly",
        content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
class GroupController {

    private static final String REVISION = "The revision you last saw, in quotes, such as \"4\"";

    private final GroupService groups;
    private final PlanningService planning;
    private final GroupCookie cookie;
    private final WebProperties web;

    GroupController(GroupService groups, PlanningService planning, GroupCookie cookie, WebProperties web) {
        this.groups = groups;
        this.planning = planning;
        this.cookie = cookie;
        this.web = web;
    }

    @PostMapping
    @Operation(summary = "Create a group", description = "Makes the caller its host. The host can then join as a member as well")
    @ApiResponse(responseCode = "201", description = "Created. The host's credential is in an HttpOnly cookie",
            useReturnTypeSchema = true)
    ResponseEntity<GroupResponses.CreatedGroup> create(@Valid @RequestBody GroupRequests.Settings request) {
        GroupService.Created created = groups.create(request.toSettings());
        UUID id = created.group().id();
        return ResponseEntity.created(URI.create("/api/groups/" + id))
                .header(HttpHeaders.SET_COOKIE, cookie.holding(id, created.credential()))
                .eTag(etag(created.group()))
                .body(new GroupResponses.CreatedGroup(
                        GroupResponses.Group.of(created.group()), invitationUrl(id, created.invitation())));
    }

    @GetMapping("/{groupId}")
    @Operation(summary = "Read a group", description = "For its host and members only")
    ResponseEntity<GroupResponses.Group> read(@PathVariable UUID groupId, @Parameter(hidden = true) Principal caller) {
        return withRevision(groups.view(groupId, caller.getName()));
    }

    @PutMapping("/{groupId}/settings")
    @Operation(summary = "Change the settings", description = "For the host only")
    ResponseEntity<GroupResponses.Group> changeSettings(@PathVariable UUID groupId,
            @Parameter(description = REVISION) @RequestHeader(HttpHeaders.IF_MATCH) String ifMatch,
            @Valid @RequestBody GroupRequests.Settings request, @Parameter(hidden = true) Principal caller) {
        return withRevision(groups.changeSettings(groupId, caller.getName(), revision(ifMatch), request.toSettings()));
    }

    @PostMapping("/{groupId}/close")
    @Operation(summary = "Close a group", description = "For the host only. The group can still be read and planned until it expires")
    ResponseEntity<GroupResponses.Group> close(@PathVariable UUID groupId,
            @Parameter(description = REVISION) @RequestHeader(HttpHeaders.IF_MATCH) String ifMatch,
            @Parameter(hidden = true) Principal caller) {
        return withRevision(groups.close(groupId, caller.getName(), revision(ifMatch)));
    }

    @PostMapping("/{groupId}/invitation")
    @Operation(summary = "Replace the invitation link",
            description = "For the host only. The previous link stops working, and members keep their access")
    GroupResponses.Invitation replaceInvitation(@PathVariable UUID groupId, @Parameter(hidden = true) Principal caller) {
        return new GroupResponses.Invitation(invitationUrl(groupId, groups.replaceInvitation(groupId, caller.getName())));
    }

    @PostMapping("/{groupId}/invitation/preview")
    @Operation(summary = "Look at an invitation before joining", description = "Also says what other members will see")
    GroupResponses.InvitationPreview preview(@PathVariable UUID groupId, @Valid @RequestBody GroupRequests.Preview request) {
        return GroupResponses.InvitationPreview.of(groups.preview(groupId, request.invitation()));
    }

    @PostMapping("/{groupId}/members")
    @Operation(summary = "Join a group", description = "With the secret from the invitation link, or as the host of the group")
    @ApiResponse(responseCode = "201", description = "Joined. A new member's credential is in an HttpOnly cookie",
            useReturnTypeSchema = true)
    ResponseEntity<GroupResponses.Group> join(@PathVariable UUID groupId, @Valid @RequestBody GroupRequests.Join request,
            @Parameter(hidden = true) Principal caller) {
        GroupService.Joined joined = groups.join(groupId, caller == null ? null : caller.getName(),
                request.invitation(), request.member().toDetails());
        ResponseEntity.BodyBuilder response = ResponseEntity.created(
                URI.create("/api/groups/" + groupId + "/members/" + joined.group().memberId())).eTag(etag(joined.group()));
        joined.credential().ifPresent(credential -> response.header(HttpHeaders.SET_COOKIE, cookie.holding(groupId, credential)));
        return response.body(GroupResponses.Group.of(joined.group()));
    }

    @PutMapping("/{groupId}/members/{memberId}")
    @Operation(summary = "Change your own details", description = "Nobody else's, not even as the host")
    ResponseEntity<GroupResponses.Group> changeMember(@PathVariable UUID groupId, @PathVariable UUID memberId,
            @Parameter(description = REVISION) @RequestHeader(HttpHeaders.IF_MATCH) String ifMatch,
            @Valid @RequestBody GroupRequests.Member request, @Parameter(hidden = true) Principal caller) {
        return withRevision(groups.changeMember(
                groupId, caller.getName(), revision(ifMatch), memberId, request.toDetails()));
    }

    @DeleteMapping("/{groupId}/members/{memberId}")
    @Operation(summary = "Leave a group or remove a member",
            description = "Members can remove themselves, and the host can remove anyone. Access ends at once")
    @ApiResponse(responseCode = "204", description = "Removed")
    ResponseEntity<Void> removeMember(@PathVariable UUID groupId, @PathVariable UUID memberId,
            @Parameter(description = REVISION) @RequestHeader(HttpHeaders.IF_MATCH) String ifMatch,
            @Parameter(hidden = true) Principal caller) {
        boolean stillHasAccess = groups.removeMember(groupId, caller.getName(), revision(ifMatch), memberId);
        ResponseEntity.HeadersBuilder<?> response = ResponseEntity.noContent();
        return (stillHasAccess ? response : response.header(HttpHeaders.SET_COOKIE, cookie.removed(groupId))).build();
    }

    @PostMapping("/{groupId}/recommendations")
    @Operation(summary = "Plan the meeting", description = "Uses the group as it is now. Ask again after any change. "
            + "If the group changes during the calculation, the answer is 409 with the code STALE_REVISION")
    @ApiResponse(responseCode = "200", description = "The best meetings, or the reason there are none", useReturnTypeSchema = true)
    PlanResponse plan(@PathVariable UUID groupId, @Parameter(hidden = true) Principal caller) {
        return PlanResponse.of(planning.plan(groupId, caller.getName()));
    }

    private static ResponseEntity<GroupResponses.Group> withRevision(GroupView group) {
        return ResponseEntity.ok().eTag(etag(group)).body(GroupResponses.Group.of(group));
    }

    private static String etag(GroupView group) {
        return "\"" + group.revision() + "\"";
    }

    private static long revision(String ifMatch) {
        if (!ifMatch.matches("\"\\d{1,18}\"")) {
            throw GroupProblem.invalid("If-Match", "must be a revision in quotes, such as \"4\"");
        }
        return Long.parseLong(ifMatch.substring(1, ifMatch.length() - 1));
    }

    /** Browsers do not send the part after # to any server, so the secret stays out of logs and referrers. */
    private String invitationUrl(UUID groupId, String invitation) {
        return web.frontendUrl() + "/join#" + groupId + "." + invitation;
    }
}
