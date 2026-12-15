package com.shk.gatekeeper.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class JpaAuditingConfigTest {

	private final CurrentUser currentUser = mock(CurrentUser.class);

	@Test
	void auditorIsTheActingUser() {
		UUID userId = UUID.randomUUID();
		when(currentUser.id()).thenReturn(Optional.of(userId));

		assertThat(new JpaAuditingConfig().auditorAware(currentUser).getCurrentAuditor()).contains(userId.toString());
	}

	@Test
	void auditorIsSystemWithoutAnActingUser() {
		when(currentUser.id()).thenReturn(Optional.empty());

		assertThat(new JpaAuditingConfig().auditorAware(currentUser).getCurrentAuditor()).contains("system");
	}
}
