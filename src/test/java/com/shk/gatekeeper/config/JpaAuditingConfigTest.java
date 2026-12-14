package com.shk.gatekeeper.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class JpaAuditingConfigTest {

	@Test
	void auditorIsSystem() {
		assertThat(new JpaAuditingConfig().auditorAware().getCurrentAuditor()).contains("system");
	}
}
