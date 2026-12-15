package com.shk.gatekeeper.dto.response;

import java.time.Instant;

/** An application. */
public record ApplicationResponse(
		String code,
		String name,
		boolean active,
		long version,
		Instant createdAt,
		Instant updatedAt,
		String updatedBy) {
}
