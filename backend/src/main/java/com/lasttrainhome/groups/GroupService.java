package com.lasttrainhome.groups;

import com.lasttrainhome.groups.GroupProblem.Reason;
import com.lasttrainhome.timetable.Timetables;
import com.lasttrainhome.transit.Timetable;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.IntStream;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The rules for meeting groups.
 *
 * <p>Every change first locks the group's row, so changes to one group happen one after another.
 * Access, expiry, closing and the revision are then checked in the same transaction as the change,
 * and none of them can become untrue before it is saved.
 */
@Service
public class GroupService {

    static final int MOST_MEMBERS = 8;

    private final MeetingGroupRepository groups;
    private final GroupMemberRepository members;
    private final AccessGrantRepository grants;
    private final Timetables timetables;
    private final GroupProperties properties;
    private final Clock clock;

    GroupService(MeetingGroupRepository groups, GroupMemberRepository members, AccessGrantRepository grants,
            Timetables timetables, GroupProperties properties, Clock clock) {
        this.groups = groups;
        this.members = members;
        this.grants = grants;
        this.timetables = timetables;
        this.properties = properties;
        this.clock = clock;
    }

    /** The secrets are returned only here, because only their hashes are stored. */
    public record Created(GroupView group, String credential, String invitation) {
    }

    /** @param credential the new member's credential, or empty for a host, who already has one */
    public record Joined(GroupView group, Optional<String> credential) {
    }

    /** What someone can see before joining. It does not say who the members are. */
    public record Preview(GroupSettings settings, int placesLeft, Instant expiresAt) {
    }

    @Transactional
    public Created create(GroupSettings settings) {
        requireCovered(settings);
        String credential = Secrets.create();
        String invitation = Secrets.create();
        Instant now = clock.instant();
        MeetingGroup group = groups.save(new MeetingGroup(settings, Secrets.hash(invitation), now, properties.lifetime()));
        AccessGrant host = grants.save(new AccessGrant(group.id(), null, Role.HOST, Secrets.hash(credential), now));
        return new Created(view(group, host, List.of()), credential, invitation);
    }

    /** One consistent view, even if the group changes between the queries. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public GroupView view(UUID groupId, String tokenHash) {
        AccessGrant grant = requireGrant(groupId, tokenHash);
        MeetingGroup group = requireNotExpired(groups.findById(groupId).orElseThrow(GroupService::noAccess));
        return view(group, grant, members.findByGroupIdOrderBySlot(groupId));
    }

    @Transactional(readOnly = true)
    public Preview preview(UUID groupId, String invitation) {
        MeetingGroup group = groups.findById(groupId).orElseThrow(GroupService::invalidInvitation);
        requireInvitation(group, invitation);
        requireOpen(group);
        return new Preview(group.settings(), MOST_MEMBERS - members.findByGroupIdOrderBySlot(groupId).size(), group.expiresAt());
    }

    /**
     * Adds a member. A host joins with the credential they already have, and anyone else needs the
     * invitation.
     *
     * @param tokenHash the hash of a credential for this group, or null
     * @param invitation the invitation, or null
     */
    @Transactional
    public Joined join(UUID groupId, String tokenHash, String invitation, MemberDetails details) {
        requireStations(details);
        MeetingGroup group = groups.findAndLock(groupId).orElseThrow(GroupService::invalidInvitation);
        Optional<AccessGrant> existing =
                tokenHash == null ? Optional.empty() : grants.findByTokenHashAndGroupId(tokenHash, groupId);
        if (existing.isEmpty()) {
            requireInvitation(group, invitation);
        }
        requireOpen(group);
        if (existing.isPresent() && existing.get().memberId() != null) {
            throw new GroupProblem(Reason.ALREADY_JOINED, "You have already joined this group");
        }

        List<GroupMember> current = members.findByGroupIdOrderBySlot(groupId);
        requireFreeName(current, null, details.name());
        int slot = IntStream.rangeClosed(1, MOST_MEMBERS)
                .filter(number -> current.stream().noneMatch(member -> member.slot() == number))
                .findFirst()
                .orElseThrow(() -> new GroupProblem(Reason.GROUP_FULL, "This group already has " + MOST_MEMBERS + " members"));
        GroupMember member = members.save(new GroupMember(groupId, slot, details));
        group.recordChange();

        if (existing.isPresent()) {
            existing.get().takePartAs(member.id());
            return new Joined(view(group, existing.get(), members.findByGroupIdOrderBySlot(groupId)), Optional.empty());
        }
        String credential = Secrets.create();
        AccessGrant grant = grants.save(
                new AccessGrant(groupId, member.id(), Role.MEMBER, Secrets.hash(credential), clock.instant()));
        return new Joined(view(group, grant, members.findByGroupIdOrderBySlot(groupId)), Optional.of(credential));
    }

    @Transactional
    public GroupView changeMember(UUID groupId, String tokenHash, long revision, UUID memberId, MemberDetails details) {
        requireStations(details);
        Change change = begin(groupId, tokenHash);
        if (!change.grant().isFor(memberId)) {
            throw new GroupProblem(Reason.OTHER_MEMBER, "You can change only your own details");
        }
        requireRevision(change.group(), revision);
        List<GroupMember> current = members.findByGroupIdOrderBySlot(groupId);
        requireFreeName(current, memberId, details.name());
        requireMember(current, memberId).change(details);
        change.group().recordChange();
        return view(change.group(), change.grant(), current);
    }

    /**
     * Members remove themselves to leave, and a host can remove anyone.
     *
     * @return whether the person asking still has access to the group
     */
    @Transactional
    public boolean removeMember(UUID groupId, String tokenHash, long revision, UUID memberId) {
        Change change = begin(groupId, tokenHash);
        AccessGrant grant = change.grant();
        if (!grant.isFor(memberId) && !grant.isHost()) {
            throw new GroupProblem(Reason.HOST_ONLY, "Only the host can remove other members");
        }
        requireRevision(change.group(), revision);
        GroupMember member = requireMember(members.findByGroupIdOrderBySlot(groupId), memberId);
        if (grant.isHost() && grant.isFor(memberId)) {
            // A host who stops taking part still manages the group, so this grant must outlive the member.
            grant.stopTakingPart();
            grants.flush();
        }
        // The database deletes the member's grant with it, which ends their access.
        members.delete(member);
        change.group().recordChange();
        return grant.isHost();
    }

    @Transactional
    public GroupView changeSettings(UUID groupId, String tokenHash, long revision, GroupSettings settings) {
        requireCovered(settings);
        Change change = beginAsHost(groupId, tokenHash);
        requireRevision(change.group(), revision);
        change.group().changeSettings(settings);
        return view(change.group(), change.grant(), members.findByGroupIdOrderBySlot(groupId));
    }

    @Transactional
    public GroupView close(UUID groupId, String tokenHash, long revision) {
        Change change = beginAsHost(groupId, tokenHash);
        requireRevision(change.group(), revision);
        change.group().close();
        return view(change.group(), change.grant(), members.findByGroupIdOrderBySlot(groupId));
    }

    /** Creates a new invitation and makes the previous one useless. Members keep their access. */
    @Transactional
    public String replaceInvitation(UUID groupId, String tokenHash) {
        String invitation = Secrets.create();
        beginAsHost(groupId, tokenHash).group().replaceInvitation(Secrets.hash(invitation));
        return invitation;
    }

    /**
     * Makes sure that a plan still describes the group. Between reading the group and this check
     * no transaction is open, so a long calculation holds neither a lock nor a connection.
     */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public void requireUnchanged(UUID groupId, String tokenHash, long revision) {
        requireGrant(groupId, tokenHash);
        requireRevision(requireNotExpired(groups.findById(groupId).orElseThrow(GroupService::noAccess)), revision);
    }

    /** Can be repeated at any time, and by several copies of the application at once. */
    @Transactional
    public int deleteExpired() {
        return groups.deleteExpired(clock.instant());
    }

    private record Change(MeetingGroup group, AccessGrant grant) {
    }

    /** Locks the group before checking anything, so that the checks stay true until the change is saved. */
    private Change begin(UUID groupId, String tokenHash) {
        MeetingGroup group = groups.findAndLock(groupId).orElseThrow(GroupService::noAccess);
        AccessGrant grant = requireGrant(groupId, tokenHash);
        requireOpen(group);
        return new Change(group, grant);
    }

    private Change beginAsHost(UUID groupId, String tokenHash) {
        Change change = begin(groupId, tokenHash);
        if (!change.grant().isHost()) {
            throw new GroupProblem(Reason.HOST_ONLY, "Only the host can do this");
        }
        return change;
    }

    private AccessGrant requireGrant(UUID groupId, String tokenHash) {
        return grants.findByTokenHashAndGroupId(tokenHash, groupId).orElseThrow(GroupService::noAccess);
    }

    private static void requireInvitation(MeetingGroup group, String invitation) {
        if (invitation == null || !Secrets.matches(invitation, group.invitationHash())) {
            throw invalidInvitation();
        }
    }

    private void requireOpen(MeetingGroup group) {
        requireNotExpired(group);
        if (group.isClosed()) {
            throw new GroupProblem(Reason.GROUP_CLOSED, "The host has closed this group, so it cannot be changed");
        }
    }

    private MeetingGroup requireNotExpired(MeetingGroup group) {
        if (group.isExpired(clock.instant())) {
            throw new GroupProblem(Reason.GROUP_EXPIRED, "This group has expired");
        }
        return group;
    }

    private static void requireRevision(MeetingGroup group, long revision) {
        if (group.revision() != revision) {
            throw new GroupProblem(Reason.STALE_REVISION,
                    "The group has changed since you loaded it. Load it again and repeat your change");
        }
    }

    private static GroupMember requireMember(List<GroupMember> members, UUID memberId) {
        return members.stream().filter(member -> member.id().equals(memberId)).findFirst()
                .orElseThrow(() -> new GroupProblem(Reason.MEMBER_NOT_FOUND, "This person is not in the group"));
    }

    private static void requireFreeName(List<GroupMember> members, UUID except, String name) {
        if (members.stream().anyMatch(member ->
                !member.id().equals(except) && member.details().name().equalsIgnoreCase(name))) {
            throw new GroupProblem(Reason.NAME_TAKEN, "Someone in this group already uses that name");
        }
    }

    private void requireCovered(GroupSettings settings) {
        Timetable timetable = timetables.current().timetable();
        if (!timetable.covers(settings.travelDate())) {
            throw GroupProblem.invalid("travelDate", "must be a date in the timetable, which runs from "
                    + timetable.coveredFrom() + " to " + timetable.coveredUntil());
        }
    }

    private void requireStations(MemberDetails details) {
        Timetable timetable = timetables.current().timetable();
        if (!timetable.hasStation(details.originStationId())) {
            throw GroupProblem.invalid("originStationId", "is not a station in the timetable");
        }
        if (!timetable.hasStation(details.homeStationId())) {
            throw GroupProblem.invalid("homeStationId", "is not a station in the timetable");
        }
    }

    private static GroupView view(MeetingGroup group, AccessGrant grant, List<GroupMember> members) {
        return new GroupView(group.id(), group.settings(), group.isClosed(), group.revision(), group.expiresAt(),
                members.stream().map(member -> new GroupView.Member(member.id(), member.details())).toList(),
                grant.role(), grant.memberId());
    }

    private static GroupProblem noAccess() {
        return new GroupProblem(Reason.NO_ACCESS, "You do not have access to this group, or it no longer exists");
    }

    private static GroupProblem invalidInvitation() {
        return new GroupProblem(Reason.INVITATION_INVALID, "This invitation is not valid. Ask the host for a new link");
    }
}
