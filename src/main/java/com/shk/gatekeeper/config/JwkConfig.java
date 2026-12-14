package com.shk.gatekeeper.config;

import java.io.IOException;
import java.io.InputStream;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.Resource;
import org.springframework.security.converter.RsaKeyConverters;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.SecurityContext;

/**
 * The RSA key that signs every token, published (public part only) at {@code /oauth2/jwks}.
 * <p>
 * It must survive restarts, or every token already issued stops being valid: outside the
 * {@code local} profile it is read from two PEM files, {@code gatekeeper.jwt.public-key}
 * (X.509) and {@code gatekeeper.jwt.private-key} (PKCS#8), e.g. {@code file:/secrets/jwt.pem}.
 * Startup fails if they are missing. The key id is the key's own thumbprint (RFC 7638).
 */
@Configuration
public class JwkConfig {

	@Bean
	@Profile("!local")
	JWKSource<SecurityContext> jwkSource(@Value("${gatekeeper.jwt.public-key}") Resource publicKey,
			@Value("${gatekeeper.jwt.private-key}") Resource privateKey) throws IOException, JOSEException {
		try (InputStream publicPem = publicKey.getInputStream(); InputStream privatePem = privateKey.getInputStream()) {
			return jwkSource(RsaKeyConverters.x509().convert(publicPem), RsaKeyConverters.pkcs8().convert(privatePem));
		}
	}

	/**
	 * Local development only: a new key at every start, so no key is ever stored in the
	 * repository. A restart makes local tokens invalid (log in again).
	 */
	@Bean
	@Profile("local")
	JWKSource<SecurityContext> localJwkSource() throws NoSuchAlgorithmException, JOSEException {
		return generatedJwkSource();
	}

	static JWKSource<SecurityContext> generatedJwkSource() throws NoSuchAlgorithmException, JOSEException {
		KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
		generator.initialize(2048);
		KeyPair keyPair = generator.generateKeyPair();
		return jwkSource((RSAPublicKey) keyPair.getPublic(), (RSAPrivateKey) keyPair.getPrivate());
	}

	static JWKSource<SecurityContext> jwkSource(RSAPublicKey publicKey, RSAPrivateKey privateKey) throws JOSEException {
		// Two files from different key pairs would sign tokens nobody can verify: fail at startup.
		if (!publicKey.getModulus().equals(privateKey.getModulus())) {
			throw new IllegalStateException("gatekeeper.jwt.public-key and private-key are not the same key pair");
		}
		RSAKey key = new RSAKey.Builder(publicKey).privateKey(privateKey).keyIDFromThumbprint().build();
		return new ImmutableJWKSet<>(new JWKSet(key));
	}
}
