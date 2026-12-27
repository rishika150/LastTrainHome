package com.lasttrainhome.groups;

/** A request that the rules for groups do not allow. The message is safe to show to the person asking. */
public final class GroupProblem extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public enum Reason {
        /** Also used when the group does not exist, so that nobody can find out which groups do. */
        NO_ACCESS,
        HOST_ONLY,
        OTHER_MEMBER,
        INVITATION_INVALID,
        MEMBER_NOT_FOUND,
        GROUP_EXPIRED,
        GROUP_CLOSED,
        GROUP_FULL,
        NAME_TAKEN,
        ALREADY_JOINED,
        STALE_REVISION,
        INVALID_VALUE,
        TOO_FEW_MEMBERS,
        STATION_NOT_IN_TIMETABLE,
        PLANNER_BUSY
    }

    private final Reason reason;
    private final String field;

    public GroupProblem(Reason reason, String message) {
        this(reason, null, message);
    }

    private GroupProblem(Reason reason, String field, String message) {
        super(message);
        this.reason = reason;
        this.field = field;
    }

    public static GroupProblem invalid(String field, String message) {
        return new GroupProblem(Reason.INVALID_VALUE, field, message);
    }

    public Reason reason() {
        return reason;
    }

    /** The field that has an invalid value, or null. */
    public String field() {
        return field;
    }
}
