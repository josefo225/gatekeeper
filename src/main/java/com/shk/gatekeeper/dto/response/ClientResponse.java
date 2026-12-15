package com.shk.gatekeeper.dto.response;

import java.time.Instant;
import java.util.List;

/** An OAuth2 client (public, PKCE required, no consent screen). Lists are sorted. */
public record ClientResponse(
		String clientId,
		String name,
		ApplicationSummaryResponse application,
		List<String> redirectUris,
		List<String> postLogoutRedirectUris,
		List<String> scopes,
		Instant createdAt) {
}
