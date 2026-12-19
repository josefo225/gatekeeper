package com.shk.gatekeeper.dto.request;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class UserRequestsTest {

	@Test
	void createDropsSpacesAroundEmailAndNameButNotInThePassword() {
		UserCreateRequest request = new UserCreateRequest(" ana@example.com ", " Ana López ", " temporary password ");

		assertThat(request.email()).isEqualTo("ana@example.com");
		assertThat(request.name()).isEqualTo("Ana López");
		assertThat(request.temporaryPassword()).isEqualTo(" temporary password ");
	}

	@Test
	void createNeverPrintsThePasswordOrPersonalData() {
		assertThat(new UserCreateRequest("ana@example.com", "Ana", "temporary password").toString())
				.doesNotContain("temporary password", "ana@example.com", "Ana");
	}

	@Test
	void updateDropsSpacesAroundEmailAndName() {
		UserUpdateRequest request = new UserUpdateRequest(" ana@example.com ", " Ana López ", 1L);

		assertThat(request.email()).isEqualTo("ana@example.com");
		assertThat(request.name()).isEqualTo("Ana López");
	}

	@Test
	void missingValuesStayNullSoValidationReportsThem() {
		UserCreateRequest create = new UserCreateRequest(null, null, null);
		UserUpdateRequest update = new UserUpdateRequest(null, null, null);

		assertThat(create.email()).isNull();
		assertThat(create.name()).isNull();
		assertThat(update.email()).isNull();
		assertThat(update.name()).isNull();
	}
}
