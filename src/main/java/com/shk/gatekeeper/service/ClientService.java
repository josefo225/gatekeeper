package com.shk.gatekeeper.service;

import java.net.URI;
import java.net.URISyntaxException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.oidc.OidcScopes;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.settings.ClientSettings;
import org.springframework.security.oauth2.server.authorization.settings.TokenSettings;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.shk.gatekeeper.config.CurrentUser;
import com.shk.gatekeeper.dto.request.ClientCreateRequest;
import com.shk.gatekeeper.dto.request.ClientUpdateRequest;
import com.shk.gatekeeper.dto.response.ClientResponse;
import com.shk.gatekeeper.entity.Application;
import com.shk.gatekeeper.exception.BusinessRuleException;
import com.shk.gatekeeper.exception.ResourceNotFoundException;
import com.shk.gatekeeper.mapper.ApplicationMapper;
import com.shk.gatekeeper.repository.ApplicationRepository;

/**
 * The admin API's OAuth2 clients. They live in Spring Authorization Server's own table
 * ({@link RegisteredClientRepository}), linked to their application in {@code application_client}.
 * Every client is public (no secret) with PKCE required and no consent screen (first-party apps);
 * it gets refresh tokens, rotated on every use. Its token lifetimes are
 * {@code gatekeeper.token.access-ttl} and {@code gatekeeper.token.refresh-ttl} when it is registered.
 * <p>
 * Spring's table has no version and no "active" column (never added): the last change wins, and
 * deleting is final. Deleting also removes the client's stored authorizations, which Spring
 * can't read without their client.
 */
@Service
@Transactional(readOnly = true)
public class ClientService {

	private static final Logger log = LoggerFactory.getLogger(ClientService.class);

	/** The scopes a client may request; {@code openid} is always required. */
	static final Set<String> ALLOWED_SCOPES = Set.of(OidcScopes.OPENID, OidcScopes.PROFILE, OidcScopes.EMAIL);

	/** Plain http is only for apps on the same machine (OAuth 2.1, RFC 8252). */
	private static final Set<String> LOOPBACK_HOSTS = Set.of("localhost", "127.0.0.1", "[::1]");

	private final RegisteredClientRepository registeredClientRepository;
	private final ApplicationRepository applicationRepository;
	private final ApplicationMapper applicationMapper;
	private final JdbcOperations jdbcOperations;
	private final CurrentUser currentUser;
	private final Duration accessTokenTtl;
	private final Duration refreshTokenTtl;

	public ClientService(RegisteredClientRepository registeredClientRepository,
			ApplicationRepository applicationRepository, ApplicationMapper applicationMapper,
			JdbcOperations jdbcOperations, CurrentUser currentUser,
			@Value("${gatekeeper.token.access-ttl}") Duration accessTokenTtl,
			@Value("${gatekeeper.token.refresh-ttl}") Duration refreshTokenTtl) {
		this.registeredClientRepository = registeredClientRepository;
		this.applicationRepository = applicationRepository;
		this.applicationMapper = applicationMapper;
		this.jdbcOperations = jdbcOperations;
		this.currentUser = currentUser;
		this.accessTokenTtl = accessTokenTtl;
		this.refreshTokenTtl = refreshTokenTtl;
	}

	/** An application's clients, sorted by client id (an application has only a few). */
	public List<ClientResponse> list(String applicationCode) {
		Application application = findApplication(applicationCode);
		return applicationRepository.findRegisteredClientIds(application.getId()).stream()
				.map(registeredClientRepository::findById)
				.filter(Objects::nonNull)
				.map(client -> toResponse(client, application))
				.sorted(Comparator.comparing(ClientResponse::clientId))
				.toList();
	}

	public ClientResponse get(String applicationCode, String clientId) {
		Application application = findApplication(applicationCode);
		return toResponse(findClient(application, clientId), application);
	}

	@Transactional
	public ClientResponse create(String applicationCode, ClientCreateRequest request) {
		Application application = findApplication(applicationCode);
		if (!application.isActive()) {
			throw new BusinessRuleException("application.inactive", "The application " + applicationCode
					+ " is closed", Map.of("applicationCode", applicationCode));
		}
		if (registeredClientRepository.findByClientId(request.clientId()) != null) {
			throw new BusinessRuleException("client.clientIdTaken", "A client with id " + request.clientId()
					+ " already exists", Map.of("clientId", request.clientId()));
		}
		List<String> redirectUris = redirectUris(request.redirectUris());
		List<String> postLogoutRedirectUris = redirectUris(request.postLogoutRedirectUris());
		List<String> scopes = scopes(request.scopes());
		RegisteredClient client = RegisteredClient.withId(UUID.randomUUID().toString())
				.clientId(request.clientId())
				.clientIdIssuedAt(Instant.now())
				.clientName(request.name())
				.clientAuthenticationMethod(ClientAuthenticationMethod.NONE)
				.authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
				.authorizationGrantType(AuthorizationGrantType.REFRESH_TOKEN)
				.redirectUris(uris -> uris.addAll(redirectUris))
				.postLogoutRedirectUris(uris -> uris.addAll(postLogoutRedirectUris))
				.scopes(set -> set.addAll(scopes))
				.clientSettings(ClientSettings.builder()
						.requireProofKey(true)
						.requireAuthorizationConsent(false)
						.build())
				.tokenSettings(TokenSettings.builder()
						.accessTokenTimeToLive(accessTokenTtl)
						// Rotated on every use: a used refresh token can't be used again.
						.reuseRefreshTokens(false)
						.refreshTokenTimeToLive(refreshTokenTtl)
						.build())
				.build();
		registeredClientRepository.save(client);
		applicationRepository.addClient(client.getId(), application.getId());
		log.info("Client registered: clientId={}, application={}, by={}", client.getClientId(), applicationCode, actor());
		return toResponse(client, application);
	}

	/** Replaces the name, URIs and scopes; everything else (id, PKCE, token lifetime) stays. */
	@Transactional
	public ClientResponse update(String applicationCode, String clientId, ClientUpdateRequest request) {
		Application application = findApplication(applicationCode);
		RegisteredClient existing = findClient(application, clientId);
		List<String> redirectUris = redirectUris(request.redirectUris());
		List<String> postLogoutRedirectUris = redirectUris(request.postLogoutRedirectUris());
		List<String> scopes = scopes(request.scopes());
		RegisteredClient client = RegisteredClient.from(existing)
				.clientName(request.name())
				.redirectUris(uris -> replace(uris, redirectUris))
				.postLogoutRedirectUris(uris -> replace(uris, postLogoutRedirectUris))
				.scopes(set -> replace(set, scopes))
				.build();
		registeredClientRepository.save(client);
		log.info("Client updated: clientId={}, application={}, by={}", clientId, applicationCode, actor());
		return toResponse(client, application);
	}

	/** Deletes the client, its link and its stored authorizations: its tokens stop working. */
	@Transactional
	public void delete(String applicationCode, String clientId) {
		RegisteredClient client = findClient(findApplication(applicationCode), clientId);
		jdbcOperations.update("DELETE FROM application_client WHERE registered_client_id = ?", client.getId());
		jdbcOperations.update("DELETE FROM oauth2_authorization WHERE registered_client_id = ?", client.getId());
		jdbcOperations.update("DELETE FROM oauth2_authorization_consent WHERE registered_client_id = ?", client.getId());
		jdbcOperations.update("DELETE FROM oauth2_registered_client WHERE id = ?", client.getId());
		log.info("Client deleted: clientId={}, application={}, by={}", clientId, applicationCode, actor());
	}

	/**
	 * Whether a redirect URI is acceptable: absolute, no fragment, no comma (Spring stores the
	 * list comma separated); {@code https}, {@code http} only on the loopback host, or a native
	 * app's private scheme in reverse domain form (e.g. {@code com.example.app:/callback}).
	 */
	static boolean isValidRedirectUri(String value) {
		if (value.contains(",")) {
			return false;
		}
		URI uri;
		try {
			uri = new URI(value);
		} catch (URISyntaxException e) {
			return false;
		}
		if (!uri.isAbsolute() || uri.getRawFragment() != null) {
			return false;
		}
		String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
		return switch (scheme) {
			case "https" -> uri.getHost() != null;
			case "http" -> uri.getHost() != null && LOOPBACK_HOSTS.contains(uri.getHost().toLowerCase(Locale.ROOT));
			default -> scheme.contains(".");
		};
	}

	private static List<String> redirectUris(List<String> uris) {
		List<String> result = distinct(uris);
		for (String uri : result) {
			if (!isValidRedirectUri(uri)) {
				throw new BusinessRuleException("client.invalidRedirectUri", "Invalid redirect URI: " + uri,
						Map.of("uri", uri));
			}
		}
		return result;
	}

	private static List<String> scopes(List<String> scopes) {
		List<String> result = distinct(scopes);
		for (String scope : result) {
			if (!ALLOWED_SCOPES.contains(scope)) {
				throw new BusinessRuleException("client.invalidScope", "Unknown scope: " + scope, Map.of("scope", scope));
			}
		}
		if (!result.contains(OidcScopes.OPENID)) {
			throw new BusinessRuleException("client.invalidScope", "The openid scope is required",
					Map.of("scope", OidcScopes.OPENID));
		}
		return result;
	}

	private static List<String> distinct(List<String> values) {
		return new ArrayList<>(new LinkedHashSet<>(values.stream().map(String::strip).toList()));
	}

	private static void replace(Collection<String> target, List<String> values) {
		target.clear();
		target.addAll(values);
	}

	private Application findApplication(String code) {
		return applicationRepository.findByCode(code).orElseThrow(() -> new ResourceNotFoundException("Application", code));
	}

	/** The client, only if it belongs to the application (404 otherwise, as if it didn't exist). */
	private RegisteredClient findClient(Application application, String clientId) {
		RegisteredClient client = registeredClientRepository.findByClientId(clientId);
		boolean belongs = client != null && applicationRepository.findByRegisteredClientId(client.getId())
				.map(owner -> owner.getId().equals(application.getId()))
				.orElse(false);
		if (!belongs) {
			throw new ResourceNotFoundException("Client", clientId);
		}
		return client;
	}

	private ClientResponse toResponse(RegisteredClient client, Application application) {
		return new ClientResponse(client.getClientId(), client.getClientName(), applicationMapper.toSummary(application),
				sorted(client.getRedirectUris()), sorted(client.getPostLogoutRedirectUris()), sorted(client.getScopes()),
				client.getClientIdIssuedAt());
	}

	private static List<String> sorted(Set<String> values) {
		return values.stream().sorted().toList();
	}

	private String actor() {
		return currentUser.id().map(UUID::toString).orElse("system");
	}
}
