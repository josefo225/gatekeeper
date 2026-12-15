package com.shk.gatekeeper.config;

import java.util.Optional;
import java.util.UUID;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.domain.AuditorAware;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;

/**
 * Fills the audit columns ({@code created_at}, {@code updated_at}, {@code updated_by}) of
 * entities that use {@code AuditingEntityListener}.
 */
@Configuration
@EnableJpaAuditing
public class JpaAuditingConfig {

	/** Written when no user is acting (e.g. signup, startup tasks). */
	static final String SYSTEM_AUDITOR = "system";

	/** The user written to {@code updated_by}: the acting user's id, or {@code system}. */
	@Bean
	AuditorAware<String> auditorAware(CurrentUser currentUser) {
		return () -> Optional.of(currentUser.id().map(UUID::toString).orElse(SYSTEM_AUDITOR));
	}
}
