package com.shk.gatekeeper.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2ClientAuthenticationToken;

class PublicClientAuthenticationConverterTest {

	private final PublicClientAuthenticationConverter converter = new PublicClientAuthenticationConverter();

	@Test
	void aRefreshWithOnlyTheClientIdIsAPublicClient() {
		MockHttpServletRequest request = post("/oauth2/token");
		request.addParameter("grant_type", "refresh_token");
		request.addParameter("refresh_token", "the-token");
		request.addParameter("client_id", "web");

		OAuth2ClientAuthenticationToken client = (OAuth2ClientAuthenticationToken) converter.convert(request);

		assertThat(client.getPrincipal()).isEqualTo("web");
		assertThat(client.getClientAuthenticationMethod()).isEqualTo(ClientAuthenticationMethod.NONE);
		assertThat(client.getCredentials()).isNull();
		assertThat(client.getAdditionalParameters()).containsEntry("grant_type", "refresh_token")
				.doesNotContainKey("client_id");
	}

	@Test
	void aRevocationWithOnlyTheClientIdIsAPublicClient() {
		MockHttpServletRequest request = post("/oauth2/revoke");
		request.addParameter("token", "the-token");
		request.addParameter("client_id", "web");

		assertThat(converter.convert(request)).isInstanceOf(OAuth2ClientAuthenticationToken.class);
	}

	@Test
	void otherRequestsAreLeftToSpring() {
		MockHttpServletRequest codeExchange = post("/oauth2/token");
		codeExchange.addParameter("grant_type", "authorization_code");
		codeExchange.addParameter("client_id", "web");
		assertThat(converter.convert(codeExchange)).as("code exchange (PKCE: Spring)").isNull();

		MockHttpServletRequest introspection = post("/oauth2/introspect");
		introspection.addParameter("token", "the-token");
		introspection.addParameter("client_id", "web");
		assertThat(converter.convert(introspection)).as("introspection").isNull();

		MockHttpServletRequest withSecret = post("/oauth2/token");
		withSecret.addParameter("grant_type", "refresh_token");
		withSecret.addParameter("client_id", "web");
		withSecret.addParameter("client_secret", "secret");
		assertThat(converter.convert(withSecret)).as("client secret").isNull();

		MockHttpServletRequest withBasic = post("/oauth2/revoke");
		withBasic.addParameter("client_id", "web");
		withBasic.addHeader("Authorization", "Basic d2ViOnNlY3JldA==");
		assertThat(converter.convert(withBasic)).as("Authorization header").isNull();
	}

	@Test
	void aMissingOrRepeatedClientIdIsAnInvalidRequest() {
		MockHttpServletRequest missing = post("/oauth2/revoke");
		missing.addParameter("token", "the-token");
		assertThatThrownBy(() -> converter.convert(missing)).isInstanceOf(OAuth2AuthenticationException.class)
				.extracting(e -> ((OAuth2AuthenticationException) e).getError().getErrorCode()).isEqualTo("invalid_request");

		MockHttpServletRequest repeated = post("/oauth2/revoke");
		repeated.addParameter("client_id", "web", "other");
		assertThatThrownBy(() -> converter.convert(repeated)).isInstanceOf(OAuth2AuthenticationException.class);
	}

	private static MockHttpServletRequest post(String path) {
		return new MockHttpServletRequest("POST", path);
	}
}
