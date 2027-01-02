package com.shk.gatekeeper.dto.response;

import java.time.Instant;
import java.util.List;

/** An application. */
public record ApplicationResponse(
		String code,
		String name,
		boolean active,
		String defaultRole,
		boolean automaticAccess,
		List<String> requestableRoles,
		long version,
		Instant createdAt,
		Instant updatedAt,
		String updatedBy) {
}
