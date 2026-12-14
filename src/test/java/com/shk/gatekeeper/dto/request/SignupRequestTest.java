package com.shk.gatekeeper.dto.request;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class SignupRequestTest {

	@Test
	void spacesAroundEmailAndNameAreDropped() {
		SignupRequest request = new SignupRequest("  ana@example.com ", " Ana López ", " a long password ");

		assertThat(request.email()).isEqualTo("ana@example.com");
		assertThat(request.name()).isEqualTo("Ana López");
	}

	@Test
	void thePasswordIsKeptExactlyAsTyped() {
		assertThat(new SignupRequest("ana@example.com", "Ana", " a long password ").password())
				.isEqualTo(" a long password ");
	}

	@Test
	void missingValuesStayNullSoValidationReportsThem() {
		SignupRequest request = new SignupRequest(null, null, null);

		assertThat(request.email()).isNull();
		assertThat(request.name()).isNull();
		assertThat(request.password()).isNull();
	}
}
