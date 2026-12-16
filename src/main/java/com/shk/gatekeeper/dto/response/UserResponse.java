package com.shk.gatekeeper.dto.response;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** A user, with their grants. Never the password hash. */
public record UserResponse(
		UUID id,
		String email,
		String name,
		boolean active,
		boolean passwordChangeRequired,
		long version,
		Instant createdAt,
		Instant updatedAt,
		String updatedBy,
		List<UserAccessResponse> access) {
}
