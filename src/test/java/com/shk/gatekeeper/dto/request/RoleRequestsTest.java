package com.shk.gatekeeper.dto.request;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

class RoleRequestsTest {

	@Test
	void aBlankDefaultRoleIsNoRole() {
		assertThat(new ApplicationRolesRequest("  ", false, List.of(), 0L).defaultRole()).isNull();
		assertThat(new ApplicationRolesRequest(null, false, List.of(), 0L).defaultRole()).isNull();
		assertThat(new ApplicationRolesRequest(" PLAYER ", false, List.of(), 0L).defaultRole()).isEqualTo("PLAYER");
	}

	@Test
	void theReasonIsOptionalAndItsLineBreaksCountAsOneCharacter() {
		assertThat(new RoleRequestForm("tetrapod", "ORGANIZER", " \r\n ").reason()).isNull();
		assertThat(new RoleRequestForm("tetrapod", "ORGANIZER", null).reason()).isNull();
		assertThat(new RoleRequestForm("tetrapod", "ORGANIZER", "a\r\nb").reason()).isEqualTo("a\nb");
	}

	@Test
	void theReasonIsNeverPrinted() {
		assertThat(new RoleRequestForm("tetrapod", "ORGANIZER", "my own text").toString()).doesNotContain("my own text");
	}
}
