package com.shk.gatekeeper.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2ClientAuthenticationToken;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;

class PublicClientAuthenticationProviderTest {

	private final RegisteredClientRepository repository = mock(RegisteredClientRepository.class);
	private final PublicClientAuthenticationProvider provider = new PublicClientAuthenticationProvider(repository);

	@Test
	void aPublicClientIsAuthenticated() {
		RegisteredClient web = client("web", ClientAuthenticationMethod.NONE);
		when(repository.findByClientId("web")).thenReturn(web);

		OAuth2ClientAuthenticationToken result = (OAuth2ClientAuthenticationToken) provider
				.authenticate(request("web", "refresh_token"));

		assertThat(result.isAuthenticated()).isTrue();
		assertThat(result.getRegisteredClient()).isSameAs(web);
	}

	@Test
	void anUnknownClientIsInvalid() {
		assertThatThrownBy(() -> provider.authenticate(request("nobody", "refresh_token")))
				.isInstanceOf(OAuth2AuthenticationException.class)
				.extracting(e -> ((OAuth2AuthenticationException) e).getError().getErrorCode()).isEqualTo("invalid_client");
	}

	@Test
	void aClientWithASecretCantUseThisPath() {
		when(repository.findByClientId("server")).thenReturn(client("server", ClientAuthenticationMethod.CLIENT_SECRET_BASIC));

		assertThatThrownBy(() -> provider.authenticate(request("server", "refresh_token")))
				.isInstanceOf(OAuth2AuthenticationException.class)
				.extracting(e -> ((OAuth2AuthenticationException) e).getError().getErrorCode()).isEqualTo("invalid_client");
	}

	@Test
	void theCodeExchangeAndOtherMethodsAreLeftToSpring() {
		assertThat(provider.authenticate(request("web", "authorization_code"))).isNull();
		assertThat(provider.authenticate(new OAuth2ClientAuthenticationToken("web",
				ClientAuthenticationMethod.CLIENT_SECRET_POST, "secret", null))).isNull();
		verifyNoInteractions(repository);
	}

	private static OAuth2ClientAuthenticationToken request(String clientId, String grantType) {
		Map<String, Object> parameters = new HashMap<>();
		parameters.put("grant_type", grantType);
		return new OAuth2ClientAuthenticationToken(clientId, ClientAuthenticationMethod.NONE, null, parameters);
	}

	private static RegisteredClient client(String clientId, ClientAuthenticationMethod method) {
		return RegisteredClient.withId(clientId + "-id")
				.clientId(clientId)
				.clientSecret(method == ClientAuthenticationMethod.NONE ? null : "{noop}secret")
				.clientAuthenticationMethod(method)
				.authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
				.redirectUri("https://app.example.com/callback")
				.build();
	}
}
