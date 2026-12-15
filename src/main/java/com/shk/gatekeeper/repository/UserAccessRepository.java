package com.shk.gatekeeper.repository;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import com.shk.gatekeeper.entity.UserAccess;

public interface UserAccessRepository extends JpaRepository<UserAccess, Long> {

	Optional<UserAccess> findByUserIdAndApplicationId(UUID userId, Long applicationId);

	boolean existsByUserIdAndApplicationId(UUID userId, Long applicationId);

	/** Whether an active user other than {@code userId} has {@code ADMIN} on {@code gatekeeper}. */
	@Query(nativeQuery = true, value = """
			SELECT EXISTS (
			    SELECT 1 FROM user_access ua
			    JOIN user_account u ON u.id = ua.user_id
			    JOIN application a ON a.id = ua.application_id
			    WHERE a.code = 'gatekeeper' AND 'ADMIN' = ANY (ua.roles) AND u.active AND ua.user_id <> :userId)""")
	boolean existsOtherActiveAdmin(UUID userId);
}
