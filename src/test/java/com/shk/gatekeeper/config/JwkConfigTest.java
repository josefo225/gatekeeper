package com.shk.gatekeeper.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPublicKey;
import java.util.Base64;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.FileSystemResource;

import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.JWKMatcher;
import com.nimbusds.jose.jwk.JWKSelector;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.SecurityContext;

class JwkConfigTest {

	private final JwkConfig config = new JwkConfig();

	@TempDir
	Path dir;

	@Test
	void loadsTheKeyPairFromPemFilesWithTheThumbprintAsKeyId() throws Exception {
		KeyPair keyPair = keyPair();
		Path publicPem = pem("public.pem", "PUBLIC KEY", keyPair.getPublic().getEncoded());
		Path privatePem = pem("private.pem", "PRIVATE KEY", keyPair.getPrivate().getEncoded());

		RSAKey key = onlyKey(config.jwkSource(new FileSystemResource(publicPem), new FileSystemResource(privatePem)));

		assertThat(key.toRSAPublicKey()).isEqualTo((RSAPublicKey) keyPair.getPublic());
		assertThat(key.isPrivate()).isTrue();
		assertThat(key.getKeyID()).isEqualTo(key.computeThumbprint().toString());
	}

	@Test
	void filesFromDifferentKeyPairsFailAtStartup() throws Exception {
		Path publicPem = pem("public.pem", "PUBLIC KEY", keyPair().getPublic().getEncoded());
		Path privatePem = pem("private.pem", "PRIVATE KEY", keyPair().getPrivate().getEncoded());

		assertThatThrownBy(() -> config.jwkSource(new FileSystemResource(publicPem), new FileSystemResource(privatePem)))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("not the same key pair");
	}

	@Test
	void missingFilesFailAtStartup() {
		assertThatThrownBy(() -> config.jwkSource(new FileSystemResource(dir.resolve("none.pem")),
				new FileSystemResource(dir.resolve("none.pem"))))
				.isInstanceOf(java.io.IOException.class);
	}

	@Test
	void localProfileGeneratesA2048BitKey() throws Exception {
		RSAKey key = onlyKey(config.localJwkSource());

		assertThat(key.size()).isEqualTo(2048);
		assertThat(key.isPrivate()).isTrue();
		assertThat(key.getKeyID()).isNotBlank();
	}

	private static RSAKey onlyKey(JWKSource<SecurityContext> source) throws Exception {
		List<JWK> keys = source.get(new JWKSelector(new JWKMatcher.Builder().build()), null);
		assertThat(keys).hasSize(1);
		return keys.getFirst().toRSAKey();
	}

	private static KeyPair keyPair() throws Exception {
		KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
		generator.initialize(2048);
		return generator.generateKeyPair();
	}

	private Path pem(String name, String type, byte[] der) throws Exception {
		String body = Base64.getMimeEncoder(64, "\n".getBytes()).encodeToString(der);
		return Files.writeString(dir.resolve(name), "-----BEGIN " + type + "-----\n" + body + "\n-----END " + type + "-----\n");
	}
}
