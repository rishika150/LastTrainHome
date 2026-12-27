package com.lasttrainhome.groups;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface AccessGrantRepository extends JpaRepository<AccessGrant, UUID> {

    Optional<AccessGrant> findByTokenHashAndGroupId(String tokenHash, UUID groupId);
}
