package com.lasttrainhome.groups;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

interface MeetingGroupRepository extends JpaRepository<MeetingGroup, UUID> {

    /** Waits for any other change to the same group to finish. The lock is held until the transaction ends. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select g from MeetingGroup g where g.id = :id")
    Optional<MeetingGroup> findAndLock(UUID id);

    /** The database removes the members and grants of these groups as well. */
    @Modifying
    @Query("delete from MeetingGroup g where g.expiresAt <= :now")
    int deleteExpired(Instant now);
}
