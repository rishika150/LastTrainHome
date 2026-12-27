package com.lasttrainhome.groups;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import java.time.Instant;
import java.util.UUID;

/** Gives whoever holds a credential access to one group. */
@Entity
class AccessGrant {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    private UUID groupId;
    /** Null while a host is not taking part. */
    private UUID memberId;
    @Enumerated(EnumType.STRING)
    private Role role;
    private String tokenHash;
    private Instant createdAt;

    protected AccessGrant() {
    }

    AccessGrant(UUID groupId, UUID memberId, Role role, String tokenHash, Instant createdAt) {
        this.groupId = groupId;
        this.memberId = memberId;
        this.role = role;
        this.tokenHash = tokenHash;
        this.createdAt = createdAt;
    }

    boolean isHost() {
        return role == Role.HOST;
    }

    Role role() {
        return role;
    }

    UUID memberId() {
        return memberId;
    }

    boolean isFor(UUID member) {
        return member.equals(memberId);
    }

    void takePartAs(UUID member) {
        memberId = member;
    }

    void stopTakingPart() {
        memberId = null;
    }
}
