package com.shk.gatekeeper.repository;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import com.shk.gatekeeper.entity.User;

public interface UserRepository extends JpaRepository<User, UUID>, JpaSpecificationExecutor<User> {

	/** Looks up a user by email; the caller passes it already in lower case. */
	Optional<User> findByEmail(String email);

	/** Whether the email is taken; the caller passes it already in lower case. */
	boolean existsByEmail(String email);

	/** Whether the user must choose a new password before continuing (checked on login pages). */
	boolean existsByIdAndPasswordChangeRequiredTrue(UUID id);

	/**
	 * Users matching every given filter (a {@code null} filter is ignored). {@code name} and
	 * {@code email} match part of the value, ignoring case and accents; {@code hasAccess} is
	 * whether the user has a grant for any application ({@code false}: waiting for access;
	 * {@code true} includes the users whose access was removed but whose grant stays without roles).
	 * Their grants are loaded in batches when read (no N+1).
	 */
	default Page<User> search(String name, String email, Boolean active, Boolean hasAccess, Pageable pageable) {
		List<Specification<User>> filters = new ArrayList<>();
		if (name != null) {
			filters.add(TextSearch.contains("name", name));
		}
		if (email != null) {
			filters.add(TextSearch.contains("email", email));
		}
		if (active != null) {
			filters.add((root, query, cb) -> cb.equal(root.get("active"), active));
		}
		if (hasAccess != null) {
			filters.add((root, query, cb) -> hasAccess ? cb.isNotEmpty(root.get("access")) : cb.isEmpty(root.get("access")));
		}
		return findAll(Specification.allOf(filters), pageable);
	}
}
