package com.shk.gatekeeper.repository;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.shk.gatekeeper.entity.User;

public interface UserRepository extends JpaRepository<User, UUID> {

	/** Looks up a user by email; the caller passes it already in lower case. */
	Optional<User> findByEmail(String email);

	/** Whether the email is taken; the caller passes it already in lower case. */
	boolean existsByEmail(String email);
}
