package com.shk.gatekeeper.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtValidationException;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.SecurityContext;

/** The API accepts only gatekeeper's own tokens for the gatekeeper application. */
class ApiJwtDecoderTest {

	private static final String ISSUER = "http://localhost:8081";

	@Test
	void acceptsATokenForGatekeeper() throws Exception {
		JWKSource<SecurityContext> key = JwkConfig.generatedJwkSource();

		assertThat(decoder(key).decode(token(key, ISSUER, "gatekeeper", Instant.now().plusSeconds(600))).getSubject())
				.isEqualTo("user-id");
	}

	@Test
	void refusesATokenForAnotherApplication() throws Exception {
		JWKSource<SecurityContext> key = JwkConfig.generatedJwkSource();

		assertThatThrownBy(() -> decoder(key).decode(token(key, ISSUER, "mybudget", Instant.now().plusSeconds(600))))
				.isInstanceOf(JwtValidationException.class);
	}

	@Test
	void refusesATokenFromAnotherIssuer() throws Exception {
		JWKSource<SecurityContext> key = JwkConfig.generatedJwkSource();

		assertThatThrownBy(() -> decoder(key)
				.decode(token(key, "http://other:8081", "gatekeeper", Instant.now().plusSeconds(600))))
				.isInstanceOf(JwtValidationException.class);
	}

	@Test
	void refusesAnExpiredToken() throws Exception {
		JWKSource<SecurityContext> key = JwkConfig.generatedJwkSource();

		assertThatThrownBy(() -> decoder(key).decode(token(key, ISSUER, "gatekeeper", Instant.now().minusSeconds(600))))
				.isInstanceOf(JwtValidationException.class);
	}

	@Test
	void refusesATokenSignedWithAnotherKey() throws Exception {
		JWKSource<SecurityContext> key = JwkConfig.generatedJwkSource();
		JWKSource<SecurityContext> otherKey = JwkConfig.generatedJwkSource();

		assertThatThrownBy(() -> decoder(key)
				.decode(token(otherKey, ISSUER, "gatekeeper", Instant.now().plusSeconds(600))))
				.isInstanceOf(RuntimeException.class);
	}

	private static JwtDecoder decoder(JWKSource<SecurityContext> key) {
		return SecurityConfig.apiJwtDecoder(key, ISSUER);
	}

	private static String token(JWKSource<SecurityContext> key, String issuer, String audience, Instant expiresAt) {
		JwtClaimsSet claims = JwtClaimsSet.builder()
				.issuer(issuer)
				.subject("user-id")
				.audience(new ArrayList<>(List.of(audience)))
				.issuedAt(expiresAt.minusSeconds(1200))
				.expiresAt(expiresAt)
				.build();
		return new NimbusJwtEncoder(key)
				.encode(JwtEncoderParameters.from(JwsHeader.with(SignatureAlgorithm.RS256).build(), claims))
				.getTokenValue();
	}
}
