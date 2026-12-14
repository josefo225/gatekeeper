package com.shk.gatekeeper.repository;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.shk.gatekeeper.entity.UserAccess;

public interface UserAccessRepository extends JpaRepository<UserAccess, Long> {

	Optional<UserAccess> findByUserIdAndApplicationId(UUID userId, Long applicationId);
}
