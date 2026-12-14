package com.shk.gatekeeper.config;

import java.time.Duration;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.oidc.OidcScopes;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.settings.ClientSettings;
import org.springframework.security.oauth2.server.authorization.settings.TokenSettings;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.shk.gatekeeper.entity.Application;
import com.shk.gatekeeper.repository.ApplicationRepository;

/**
 * TEMPORARY: registers the {@code postman} client (public, PKCE) of the {@code gatekeeper}
 * application at startup, local profile only, so the login flow can be used from Postman and
 * tested. Replaced by the "Admin API — applications and clients" feature, which registers
 * clients (with the same settings) through the API.
 */
@Component
@Profile("local")
public class LocalClientsInitializer implements ApplicationRunner {

	static final String CLIENT_ID = "postman";
	static final String CALLBACK = "https://oauth.pstmn.io/v1/callback";
	static final String APPLICATION_CODE = "gatekeeper";

	private static final Logger log = LoggerFactory.getLogger(LocalClientsInitializer.class);

	private final RegisteredClientRepository registeredClientRepository;
	private final ApplicationRepository applicationRepository;
	private final Duration accessTokenTtl;

	public LocalClientsInitializer(RegisteredClientRepository registeredClientRepository,
			ApplicationRepository applicationRepository,
			@Value("${gatekeeper.token.access-ttl}") Duration accessTokenTtl) {
		this.registeredClientRepository = registeredClientRepository;
		this.applicationRepository = applicationRepository;
		this.accessTokenTtl = accessTokenTtl;
	}

	@Override
	@Transactional
	public void run(ApplicationArguments args) {
		if (registeredClientRepository.findByClientId(CLIENT_ID) != null) {
			return;
		}
		Application application = applicationRepository.findByCode(APPLICATION_CODE)
				.orElseThrow(() -> new IllegalStateException("The gatekeeper application is missing (sql/script.sql)"));
		RegisteredClient client = postmanClient(accessTokenTtl);
		registeredClientRepository.save(client);
		applicationRepository.addClient(client.getId(), application.getId());
		log.info("Client registered: clientId={}, application={}", CLIENT_ID, APPLICATION_CODE);
	}

	/** A public client: no secret, PKCE required, no consent screen (first-party app). */
	static RegisteredClient postmanClient(Duration accessTokenTtl) {
		return RegisteredClient.withId(UUID.randomUUID().toString())
				.clientId(CLIENT_ID)
				.clientName("Postman (local)")
				.clientAuthenticationMethod(ClientAuthenticationMethod.NONE)
				.authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
				.redirectUri(CALLBACK)
				.postLogoutRedirectUri(CALLBACK)
				.scope(OidcScopes.OPENID)
				.scope(OidcScopes.PROFILE)
				.scope(OidcScopes.EMAIL)
				.clientSettings(ClientSettings.builder()
						.requireProofKey(true)
						.requireAuthorizationConsent(false)
						.build())
				.tokenSettings(TokenSettings.builder()
						.accessTokenTimeToLive(accessTokenTtl)
						.build())
				.build();
	}
}
