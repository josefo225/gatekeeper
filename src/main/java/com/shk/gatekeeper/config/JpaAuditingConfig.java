package com.shk.gatekeeper.config;

import java.util.Optional;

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

	// TEMPORARY: there is no authenticated user yet, so every change is written as "system".
	// Replace with the acting user's id from CurrentUser (or "system" when there is none) in
	// the "Own API protection and me" feature.
	static final String SYSTEM_AUDITOR = "system";

	/** The user written to {@code updated_by}. */
	@Bean
	AuditorAware<String> auditorAware() {
		return () -> Optional.of(SYSTEM_AUDITOR);
	}
}
