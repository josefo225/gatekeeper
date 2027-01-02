package com.shk.gatekeeper.dto.response;

import java.time.Instant;

import com.shk.gatekeeper.entity.RoleRequestStatus;

/** A role a user asked for in an application. */
public record RoleRequestResponse(
		Long id,
		UserSummaryResponse user,
		ApplicationSummaryResponse application,
		String role,
		String reason,
		RoleRequestStatus status,
		long version,
		Instant createdAt,
		Instant updatedAt,
		String updatedBy) {
}
