package com.lasttrainhome.groups;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * A group as one of its people sees it.
 *
 * @param role the role of the person asking
 * @param memberId the person asking, or null for a host who is not taking part
 */
public record GroupView(UUID id, GroupSettings settings, boolean closed, long revision, Instant expiresAt,
        List<Member> members, Role role, UUID memberId) {

    public record Member(UUID id, MemberDetails details) {
    }

    public GroupView {
        members = List.copyOf(members);
    }
}
