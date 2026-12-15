package com.shk.gatekeeper.dto.response;

import java.time.Instant;
import java.util.List;

/** A user's grant for one application. */
public record UserAccessResponse(
		ApplicationSummaryResponse application,
		List<String> roles,
		long version,
		Instant createdAt,
		Instant updatedAt,
		String updatedBy) {
}
