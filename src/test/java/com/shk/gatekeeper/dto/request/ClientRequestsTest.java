package com.shk.gatekeeper.dto.request;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

class ClientRequestsTest {

	@Test
	void missingPostLogoutRedirectUrisBecomeAnEmptyList() {
		assertThat(new ClientCreateRequest("web", "Web", List.of("https://a.example.com/cb"), null, List.of("openid"))
				.postLogoutRedirectUris()).isEmpty();
		assertThat(new ClientUpdateRequest("Web", List.of("https://a.example.com/cb"), null, List.of("openid"))
				.postLogoutRedirectUris()).isEmpty();
	}
}
