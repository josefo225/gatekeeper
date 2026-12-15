package com.shk.gatekeeper.config;

import java.util.Optional;
import java.util.UUID;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

/** The user acting in the current request: the {@code sub} (user id) of its access token. */
@Component
public class CurrentUser {

	/** Empty when the request has no access token (e.g. signup, startup tasks). */
	public Optional<UUID> id() {
		Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
		return authentication instanceof JwtAuthenticationToken token
				? Optional.of(UUID.fromString(token.getName()))
				: Optional.empty();
	}
}
