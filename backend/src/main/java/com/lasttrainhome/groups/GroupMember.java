package com.lasttrainhome.groups;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import java.util.UUID;

@Entity
class GroupMember {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    private UUID groupId;
    private int slot;
    private String name;
    private String originStationId;
    private String homeStationId;
    private int availableFromMinute;
    private int homeByMinute;
    private int maxChanges;

    protected GroupMember() {
    }

    GroupMember(UUID groupId, int slot, MemberDetails details) {
        this.groupId = groupId;
        this.slot = slot;
        change(details);
    }

    UUID id() {
        return id;
    }

    int slot() {
        return slot;
    }

    MemberDetails details() {
        return new MemberDetails(name, originStationId, homeStationId, availableFromMinute, homeByMinute, maxChanges);
    }

    void change(MemberDetails details) {
        name = details.name();
        originStationId = details.originStationId();
        homeStationId = details.homeStationId();
        availableFromMinute = details.availableFromMinute();
        homeByMinute = details.homeByMinute();
        maxChanges = details.maxChanges();
    }
}
