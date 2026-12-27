package com.lasttrainhome.groups;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Entity
class MeetingGroup {

    enum Status { OPEN, CLOSED }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    private LocalDate travelDate;
    private int minimumMinutes;
    private int bufferMinutes;
    @Enumerated(EnumType.STRING)
    private Status status;
    private long revision;
    private String invitationHash;
    private Instant createdAt;
    private Instant expiresAt;

    protected MeetingGroup() {
    }

    MeetingGroup(GroupSettings settings, String invitationHash, Instant now, Duration lifetime) {
        status = Status.OPEN;
        this.invitationHash = invitationHash;
        createdAt = now;
        expiresAt = now.plus(lifetime);
        apply(settings);
        revision = 1;
    }

    UUID id() {
        return id;
    }

    GroupSettings settings() {
        return new GroupSettings(travelDate, minimumMinutes, bufferMinutes);
    }

    void changeSettings(GroupSettings settings) {
        apply(settings);
        recordChange();
    }

    boolean isClosed() {
        return status == Status.CLOSED;
    }

    void close() {
        status = Status.CLOSED;
        recordChange();
    }

    /** The exact moment of expiry already counts as expired. */
    boolean isExpired(Instant now) {
        return !now.isBefore(expiresAt);
    }

    Instant expiresAt() {
        return expiresAt;
    }

    long revision() {
        return revision;
    }

    /** Must be called for every change to the group or its members, while the group is locked. */
    void recordChange() {
        revision++;
    }

    String invitationHash() {
        return invitationHash;
    }

    void replaceInvitation(String hash) {
        invitationHash = hash;
    }

    private void apply(GroupSettings settings) {
        travelDate = settings.travelDate();
        minimumMinutes = settings.minimumMinutes();
        bufferMinutes = settings.bufferMinutes();
    }
}
