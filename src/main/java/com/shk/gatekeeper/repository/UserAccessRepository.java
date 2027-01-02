package com.shk.gatekeeper.repository;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import com.shk.gatekeeper.entity.UserAccess;

public interface UserAccessRepository extends JpaRepository<UserAccess, Long> {

	Optional<UserAccess> findByUserIdAndApplicationId(UUID userId, Long applicationId);

	boolean existsByUserIdAndApplicationId(UUID userId, Long applicationId);

	/**
	 * Gives a role to a user with no grant for the application, and does nothing if they have one
	 * (also when two browser tabs log in at the same time). Returns how many were created: 1 or 0.
	 */
	@Modifying
	@Query(nativeQuery = true, value = """
			INSERT INTO user_access (user_id, application_id, roles, created_at, updated_at, updated_by)
			VALUES (:userId, :applicationId, ARRAY[CAST(:role AS text)], now(), now(), 'system')
			ON CONFLICT (user_id, application_id) DO NOTHING""")
	int insertIfMissing(UUID userId, Long applicationId, String role);

	/** Whether an active user other than {@code userId} has {@code ADMIN} on {@code gatekeeper}. */
	@Query(nativeQuery = true, value = """
			SELECT EXISTS (
			    SELECT 1 FROM user_access ua
			    JOIN user_account u ON u.id = ua.user_id
			    JOIN application a ON a.id = ua.application_id
			    WHERE a.code = 'gatekeeper' AND 'ADMIN' = ANY (ua.roles) AND u.active AND ua.user_id <> :userId)""")
	boolean existsOtherActiveAdmin(UUID userId);
}
