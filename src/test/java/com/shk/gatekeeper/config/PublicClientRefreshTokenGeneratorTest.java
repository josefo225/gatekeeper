package com.shk.gatekeeper.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.OAuth2RefreshToken;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.settings.TokenSettings;
import org.springframework.security.oauth2.server.authorization.token.DefaultOAuth2TokenContext;
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenContext;

class PublicClientRefreshTokenGeneratorTest {

	private final PublicClientRefreshTokenGenerator generator = new PublicClientRefreshTokenGenerator();

	@Test
	void aPublicClientGetsARandomRefreshTokenWithItsLifetime() {
		Instant before = Instant.now();

		OAuth2RefreshToken first = generator.generate(context(OAuth2TokenType.REFRESH_TOKEN));
		OAuth2RefreshToken second = generator.generate(context(OAuth2TokenType.REFRESH_TOKEN));

		assertThat(first.getTokenValue()).hasSize(128).matches("[A-Za-z0-9_-]+").isNotEqualTo(second.getTokenValue());
		assertThat(first.getIssuedAt()).isBetween(before, Instant.now());
		assertThat(first.getExpiresAt()).isEqualTo(first.getIssuedAt().plus(Duration.ofDays(30)));
	}

	@Test
	void otherTokenTypesAreLeftToTheOtherGenerators() {
		assertThat(generator.generate(context(OAuth2TokenType.ACCESS_TOKEN))).isNull();
	}

	private static OAuth2TokenContext context(OAuth2TokenType type) {
		RegisteredClient client = RegisteredClient.withId("id")
				.clientId("web")
				.clientAuthenticationMethod(ClientAuthenticationMethod.NONE)
				.authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
				.authorizationGrantType(AuthorizationGrantType.REFRESH_TOKEN)
				.redirectUri("https://app.example.com/callback")
				.tokenSettings(TokenSettings.builder().refreshTokenTimeToLive(Duration.ofDays(30)).build())
				.build();
		return DefaultOAuth2TokenContext.builder()
				.registeredClient(client)
				.tokenType(type)
				.authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
				.build();
	}
}
