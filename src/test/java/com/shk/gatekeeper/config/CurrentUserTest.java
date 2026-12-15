package com.shk.gatekeeper.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

class CurrentUserTest {

	private final CurrentUser currentUser = new CurrentUser();

	@AfterEach
	void clearContext() {
		SecurityContextHolder.clearContext();
	}

	@Test
	void idIsTheTokenSubject() {
		UUID userId = UUID.randomUUID();
		Jwt jwt = Jwt.withTokenValue("token").header("alg", "RS256").subject(userId.toString()).build();
		SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));

		assertThat(currentUser.id()).contains(userId);
	}

	@Test
	void noIdWithoutAuthentication() {
		assertThat(currentUser.id()).isEmpty();
	}

	@Test
	void noIdWithoutAnAccessToken() {
		SecurityContextHolder.getContext().setAuthentication(new AnonymousAuthenticationToken("key", "anonymousUser",
				AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS")));
		assertThat(currentUser.id()).isEmpty();

		SecurityContextHolder.getContext().setAuthentication(
				UsernamePasswordAuthenticationToken.authenticated(UUID.randomUUID().toString(), null, null));
		assertThat(currentUser.id()).isEmpty();
	}
}
