create table meeting_group (
    id               uuid        primary key,
    travel_date      date        not null,
    minimum_minutes  integer     not null check (minimum_minutes between 1 and 720),
    buffer_minutes   integer     not null check (buffer_minutes between 0 and 10),
    status           varchar(10) not null check (status in ('OPEN', 'CLOSED')),
    -- Goes up with every change to the group or its members, so a stale request can be noticed.
    revision         bigint      not null check (revision > 0),
    invitation_hash  varchar(64) not null check (length(invitation_hash) = 64),
    created_at       timestamptz not null,
    expires_at       timestamptz not null,
    check (expires_at > created_at)
);

-- The regular removal of expired groups looks them up by this time.
create index meeting_group_expires_at on meeting_group (expires_at);

create table group_member (
    id                    uuid         primary key,
    group_id              uuid         not null references meeting_group (id) on delete cascade,
    -- Eight numbered places make a ninth member impossible, whatever the application does.
    slot                  integer      not null check (slot between 1 and 8),
    name                  varchar(40)  not null check (name <> ''),
    origin_station_id     varchar(100) not null,
    home_station_id       varchar(100) not null,
    -- Minutes from midnight in Asia/Kolkata on the travel date. A deadline of 1530 is 01:30 the next day.
    available_from_minute integer      not null check (available_from_minute between 0 and 1439),
    home_by_minute        integer      not null,
    max_changes           integer      not null check (max_changes between 0 and 3),
    check (home_by_minute > available_from_minute and home_by_minute <= available_from_minute + 1440),
    unique (group_id, slot),
    -- Lets a grant refer to a member together with its group, so the two cannot disagree.
    unique (group_id, id)
);

-- Names tell people apart, so "Asha" and "asha" cannot both be used in one group.
create unique index group_member_name on group_member (group_id, lower(name));

create table access_grant (
    id         uuid        primary key,
    group_id   uuid        not null references meeting_group (id) on delete cascade,
    member_id  uuid        unique,
    role       varchar(10) not null check (role in ('HOST', 'MEMBER')),
    -- Only a hash of the credential is kept. The unique constraint also serves the lookup on every request.
    token_hash varchar(64) not null unique check (length(token_hash) = 64),
    created_at timestamptz not null,
    -- A host may manage a group without taking part. Everyone else has access only as a member.
    check (role = 'HOST' or member_id is not null),
    foreign key (group_id, member_id) references group_member (group_id, id) on delete cascade
);

create unique index access_grant_one_host on access_grant (group_id) where role = 'HOST';
