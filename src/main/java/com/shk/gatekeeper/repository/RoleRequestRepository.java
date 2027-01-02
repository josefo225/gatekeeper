package com.shk.gatekeeper.repository;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import com.shk.gatekeeper.entity.RoleRequest;
import com.shk.gatekeeper.entity.RoleRequestStatus;

public interface RoleRequestRepository extends JpaRepository<RoleRequest, Long>, JpaSpecificationExecutor<RoleRequest> {

	Optional<RoleRequest> findByUserIdAndApplicationIdAndRole(UUID userId, Long applicationId, String role);

	List<RoleRequest> findByUserIdAndApplicationId(UUID userId, Long applicationId);

	/**
	 * Creates a request that waits for an admin, unless the user already has one for that role
	 * (also when two browser tabs ask at the same time). {@code toEnter}: the role is the
	 * application's default one. Returns how many were created: 1 or 0.
	 */
	@Modifying
	@Query(nativeQuery = true, value = """
			INSERT INTO role_request (user_id, application_id, role, reason, to_enter, created_at, updated_at, updated_by)
			VALUES (:userId, :applicationId, :role, CAST(:reason AS varchar), :toEnter, now(), now(), 'system')
			ON CONFLICT (user_id, application_id, role) DO NOTHING""")
	int insertIfMissing(UUID userId, Long applicationId, String role, String reason, boolean toEnter);

	/** Requests matching every given filter (a {@code null} filter is ignored). */
	default Page<RoleRequest> search(RoleRequestStatus status, String applicationCode, Pageable pageable) {
		List<Specification<RoleRequest>> filters = new ArrayList<>();
		if (status != null) {
			filters.add((root, query, cb) -> cb.equal(root.get("status"), status));
		}
		if (applicationCode != null) {
			filters.add((root, query, cb) -> cb.equal(root.get("application").get("code"), applicationCode));
		}
		return findAll(Specification.allOf(filters), pageable);
	}

	/** With the user and the application, which every response includes (no N+1). */
	@Override
	@EntityGraph(attributePaths = { "user", "application" })
	Page<RoleRequest> findAll(Specification<RoleRequest> filter, Pageable pageable);
}
