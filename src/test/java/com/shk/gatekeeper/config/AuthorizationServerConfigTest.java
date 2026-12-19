package com.shk.gatekeeper.config;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalToIgnoringCase;
import static org.hamcrest.Matchers.hasItem;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.security.Principal;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import java.util.UUID;
import java.util.Optional;
import java.util.List;
import java.util.ArrayList;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.security.oauth2.server.authorization.autoconfigure.servlet.OAuth2AuthorizationServerAutoConfiguration;
import org.springframework.boot.security.oauth2.server.authorization.autoconfigure.servlet.OAuth2AuthorizationServerJwtAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.oidc.OidcScopes;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.OAuth2RefreshToken;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.mockito.ArgumentCaptor;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationConsentService;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.settings.ClientSettings;
import org.springframework.security.oauth2.server.authorization.settings.TokenSettings;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.SecurityContext;
import com.shk.gatekeeper.controller.page.LoginController;
import com.shk.gatekeeper.controller.page.AccessPendingController;
import com.shk.gatekeeper.mapper.UserMapper;
import com.shk.gatekeeper.repository.UserRepository;
import com.shk.gatekeeper.service.AccessService;
import com.shk.gatekeeper.service.AccessService.ClientAccess;
import com.shk.gatekeeper.service.TokenClaimsCustomizer;
import com.shk.gatekeeper.service.UserService;

/**
 * The OAuth2/OIDC endpoints and their security: discovery, JWKS, the login redirect, PKCE,
 * userinfo and CORS. Clients and authorizations are mocked (no database); the key is generated.
 */
@WebMvcTest(controllers = { LoginController.class, AccessPendingController.class })
@Import({ AuthorizationServerConfig.class, SecurityConfig.class, UserService.class, CurrentUser.class,
		AuthorizationServerConfigTest.TestKey.class })
@ImportAutoConfiguration({ OAuth2AuthorizationServerAutoConfiguration.class,
		OAuth2AuthorizationServerJwtAutoConfiguration.class })
@TestPropertySource(properties = { "gatekeeper.cors.allowed-origins=http://localhost:5173",
		"spring.security.oauth2.authorizationserver.issuer=" + AuthorizationServerConfigTest.ISSUER })
class AuthorizationServerConfigTest {

	private static final UUID USER_ID = UUID.randomUUID();
	static final String ISSUER = "http://localhost:8081";
	private static final String AUTHORIZE = "/oauth2/authorize?response_type=code&client_id=postman"
			+ "&redirect_uri=https://oauth.pstmn.io/v1/callback&scope=openid&state=xyz";
	private static final String PKCE = "&code_challenge=E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM"
			+ "&code_challenge_method=S256";

	@TestConfiguration
	static class TestKey {
		@Bean
		JWKSource<SecurityContext> jwkSource() throws Exception {
			return JwkConfig.generatedJwkSource();
		}
	}

	/** The bootstrap client of sql/script.sql: public, PKCE required, no consent screen. */
	static RegisteredClient postmanClient() {
		return RegisteredClient.withId("9555dadd-3c41-4c11-8d87-7b4c994247cb")
				.clientId("postman")
				.clientName("Postman")
				.clientAuthenticationMethod(ClientAuthenticationMethod.NONE)
				.authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
				.authorizationGrantType(AuthorizationGrantType.REFRESH_TOKEN)
				.redirectUri("https://oauth.pstmn.io/v1/callback")
				.postLogoutRedirectUri("https://oauth.pstmn.io/v1/callback")
				.scope(OidcScopes.OPENID)
				.scope(OidcScopes.PROFILE)
				.scope(OidcScopes.EMAIL)
				.clientSettings(ClientSettings.builder().requireProofKey(true).requireAuthorizationConsent(false).build())
				.tokenSettings(TokenSettings.builder().accessTokenTimeToLive(Duration.ofMinutes(10))
						.reuseRefreshTokens(false).refreshTokenTimeToLive(Duration.ofDays(30)).build())
				.build();
	}

	@Autowired
	private MockMvc mockMvc;

	@MockitoBean
	private RegisteredClientRepository registeredClientRepository;

	@MockitoBean
	private OAuth2AuthorizationService authorizationService;

	@MockitoBean
	private OAuth2AuthorizationConsentService authorizationConsentService;

	@MockitoBean
	private UserRepository userRepository;

	@MockitoBean
	private UserMapper userMapper;

	@MockitoBean
	private AccessService accessService;

	/** Its claims are tested on their own (TokenClaimsCustomizerTest). */
	@MockitoBean
	private TokenClaimsCustomizer tokenClaimsCustomizer;

	// --- Refresh and revocation by public clients ---

	@Test
	void aPublicClientRefreshesWithOnlyItsClientIdAndTheRefreshTokenIsRotated() throws Exception {
		RegisteredClient postman = postmanClient();
		when(registeredClientRepository.findByClientId("postman")).thenReturn(postman);
		when(authorizationService.findByToken("old-refresh-token", OAuth2TokenType.REFRESH_TOKEN))
				.thenReturn(authorization(postman));

		MvcResult result = mockMvc.perform(post("/oauth2/token").param("grant_type", "refresh_token")
				.param("refresh_token", "old-refresh-token").param("client_id", "postman"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.access_token").exists())
				.andExpect(jsonPath("$.refresh_token").exists())
				.andReturn();

		assertThat(result.getResponse().getContentAsString()).doesNotContain("old-refresh-token");
		ArgumentCaptor<OAuth2Authorization> saved = ArgumentCaptor.forClass(OAuth2Authorization.class);
		verify(authorizationService).save(saved.capture());
		OAuth2RefreshToken rotated = saved.getValue().getRefreshToken().getToken();
		assertThat(rotated.getTokenValue()).isNotEqualTo("old-refresh-token");
		assertThat(Duration.between(rotated.getIssuedAt(), rotated.getExpiresAt())).isEqualTo(Duration.ofDays(30));
	}

	@Test
	void aRefreshByAnUnknownClientIsInvalidClient() throws Exception {
		mockMvc.perform(post("/oauth2/token").param("grant_type", "refresh_token")
				.param("refresh_token", "old-refresh-token").param("client_id", "nobody"))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.error").value("invalid_client"));
		verify(authorizationService, never()).findByToken(any(), any());
	}

	@Test
	void aPublicClientCantPretendToHaveASecret() throws Exception {
		when(registeredClientRepository.findByClientId("postman")).thenReturn(postmanClient());

		mockMvc.perform(post("/oauth2/token").param("grant_type", "refresh_token")
				.param("refresh_token", "old-refresh-token").param("client_id", "postman")
				.param("client_secret", "guess"))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.error").value("invalid_client"));
	}

	@Test
	void theCodeExchangeStillNeedsThePkceVerifier() throws Exception {
		when(registeredClientRepository.findByClientId("postman")).thenReturn(postmanClient());

		mockMvc.perform(post("/oauth2/token").param("grant_type", "authorization_code").param("code", "a-code")
				.param("redirect_uri", "https://oauth.pstmn.io/v1/callback").param("client_id", "postman"))
				.andExpect(status().isUnauthorized());
		verify(authorizationService, never()).findByToken(any(), any());
	}

	@Test
	void aPublicClientRevokesItsRefreshTokenWithOnlyItsClientId() throws Exception {
		RegisteredClient postman = postmanClient();
		when(registeredClientRepository.findByClientId("postman")).thenReturn(postman);
		when(authorizationService.findByToken(eq("old-refresh-token"), isNull())).thenReturn(authorization(postman));

		mockMvc.perform(post("/oauth2/revoke").param("token", "old-refresh-token").param("client_id", "postman"))
				.andExpect(status().isOk());

		ArgumentCaptor<OAuth2Authorization> saved = ArgumentCaptor.forClass(OAuth2Authorization.class);
		verify(authorizationService).save(saved.capture());
		assertThat(saved.getValue().getRefreshToken().isInvalidated()).isTrue();
		assertThat(saved.getValue().getAccessToken().isInvalidated()).isTrue();
	}

	@Test
	void introspectionIsNotOpenToPublicClients() throws Exception {
		when(registeredClientRepository.findByClientId("postman")).thenReturn(postmanClient());

		mockMvc.perform(post("/oauth2/introspect").param("token", "old-refresh-token").param("client_id", "postman"))
				.andExpect(status().isUnauthorized());
		verify(authorizationService, never()).findByToken(any(), any());
	}

	/** A stored login of the postman client, with an access token and a refresh token. */
	private static OAuth2Authorization authorization(RegisteredClient client) {
		Instant now = Instant.now();
		UsernamePasswordAuthenticationToken user = UsernamePasswordAuthenticationToken.authenticated(
				USER_ID.toString(), null, AuthorityUtils.NO_AUTHORITIES);
		return OAuth2Authorization.withRegisteredClient(client)
				.principalName(USER_ID.toString())
				.authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
				.authorizedScopes(new HashSet<>(List.of("profile")))
				.attribute(Principal.class.getName(), user)
				.token(new OAuth2AccessToken(OAuth2AccessToken.TokenType.BEARER, "old-access-token", now,
						now.plus(Duration.ofMinutes(10))))
				.refreshToken(new OAuth2RefreshToken("old-refresh-token", now, now.plus(Duration.ofDays(30))))
				.build();
	}

	@Test
	void discoveryPublishesTheIssuerAndTheEndpoints() throws Exception {
		mockMvc.perform(get("/.well-known/openid-configuration"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.issuer").value(ISSUER))
				.andExpect(jsonPath("$.authorization_endpoint").value(ISSUER + "/oauth2/authorize"))
				.andExpect(jsonPath("$.token_endpoint").value(ISSUER + "/oauth2/token"))
				.andExpect(jsonPath("$.jwks_uri").value(ISSUER + "/oauth2/jwks"))
				.andExpect(jsonPath("$.userinfo_endpoint").value(ISSUER + "/userinfo"))
				.andExpect(jsonPath("$.end_session_endpoint").value(ISSUER + "/connect/logout"))
				.andExpect(jsonPath("$.code_challenge_methods_supported", hasItem("S256")));
	}

	@Test
	void jwksPublishesOnlyThePublicKey() throws Exception {
		mockMvc.perform(get("/oauth2/jwks"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.keys.length()").value(1))
				.andExpect(jsonPath("$.keys[0].kty").value("RSA"))
				.andExpect(jsonPath("$.keys[0].kid").isNotEmpty())
				.andExpect(jsonPath("$.keys[0].d").doesNotExist())
				.andExpect(jsonPath("$.keys[0].p").doesNotExist());
	}

	@Test
	void authorizeWithoutASessionGoesToTheLoginPage() throws Exception {
		when(registeredClientRepository.findByClientId("postman")).thenReturn(postmanClient());

		mockMvc.perform(get(AUTHORIZE + PKCE).accept(MediaType.TEXT_HTML))
				.andExpect(status().isFound())
				.andExpect(redirectedUrl("/login"));
	}

	@Test
	void aLoggedInUserWithAccessGetsACode() throws Exception {
		RegisteredClient postman = postmanClient();
		when(registeredClientRepository.findByClientId("postman")).thenReturn(postman);
		when(accessService.findAccess(USER_ID, postman.getId()))
				.thenReturn(Optional.of(new ClientAccess("gatekeeper", new ArrayList<>(List.of("ADMIN")))));

		mockMvc.perform(get(AUTHORIZE + PKCE).with(user(USER_ID.toString())).accept(MediaType.TEXT_HTML))
				.andExpect(status().isFound())
				.andExpect(header().string(HttpHeaders.LOCATION,
						org.hamcrest.Matchers.startsWith("https://oauth.pstmn.io/v1/callback?code=")));
	}

	@Test
	void aLoggedInUserWithoutAccessGoesToTheWaitingPageInsteadOfGettingACode() throws Exception {
		RegisteredClient postman = postmanClient();
		when(registeredClientRepository.findByClientId("postman")).thenReturn(postman);
		when(accessService.findAccess(USER_ID, postman.getId())).thenReturn(Optional.empty());

		mockMvc.perform(get(AUTHORIZE + PKCE).with(user(USER_ID.toString())).accept(MediaType.TEXT_HTML))
				.andExpect(status().isFound())
				.andExpect(redirectedUrl("/access-pending"));
	}

	@Test
	void aLoggedInUserWhoMustChangeTheirPasswordGoesToTheChangePageFirst() throws Exception {
		when(registeredClientRepository.findByClientId("postman")).thenReturn(postmanClient());
		when(userRepository.existsByIdAndPasswordChangeRequiredTrue(USER_ID)).thenReturn(true);

		mockMvc.perform(get(AUTHORIZE + PKCE).with(user(USER_ID.toString())).accept(MediaType.TEXT_HTML))
				.andExpect(status().isFound())
				.andExpect(redirectedUrl("/change-password"));
		verify(accessService, never()).findAccess(any(), any());
	}

	@Test
	void theWaitingPageIsForLoggedInUsers() throws Exception {
		mockMvc.perform(get("/access-pending")).andExpect(redirectedUrl("/login"));
		mockMvc.perform(get("/access-pending").with(user(USER_ID.toString())))
				.andExpect(status().isOk())
				.andExpect(content().string(org.hamcrest.Matchers.containsString("Waiting for access")));
	}

	@Test
	void authorizeWithoutPkceIsRefused() throws Exception {
		when(registeredClientRepository.findByClientId("postman")).thenReturn(postmanClient());

		mockMvc.perform(get(AUTHORIZE).accept(MediaType.TEXT_HTML))
				.andExpect(status().isFound())
				.andExpect(header().string(HttpHeaders.LOCATION,
						org.hamcrest.Matchers.containsString("error=invalid_request")));
	}

	@Test
	void userinfoNeedsAnAccessToken() throws Exception {
		mockMvc.perform(get("/userinfo")).andExpect(status().isUnauthorized());
	}

	@Test
	void corsAllowsOnlyTheConfiguredOrigins() throws Exception {
		mockMvc.perform(options("/oauth2/token")
				.header(HttpHeaders.ORIGIN, "http://localhost:5173")
				.header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST"))
				.andExpect(status().isOk())
				.andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://localhost:5173"));

		mockMvc.perform(options("/oauth2/token")
				.header(HttpHeaders.ORIGIN, "https://evil.example.com")
				.header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST"))
				.andExpect(status().isForbidden());
	}

	@ParameterizedTest
	@ValueSource(strings = { "GET", "POST", "PUT", "PATCH", "DELETE" })
	void corsLetsOnlyTheConfiguredOriginsCallTheApi(String method) throws Exception {
		mockMvc.perform(apiPreflight("http://localhost:5173", method))
				.andExpect(status().isOk())
				.andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://localhost:5173"))
				.andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_METHODS, containsString(method)))
				.andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_HEADERS,
						equalToIgnoringCase("authorization, content-type, x-request-id")))
				.andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS));

		mockMvc.perform(apiPreflight("https://evil.example.com", method))
				.andExpect(status().isForbidden())
				.andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));
	}

	private static MockHttpServletRequestBuilder apiPreflight(String origin, String method) {
		return options("/api/v1/users/x/active")
				.header(HttpHeaders.ORIGIN, origin)
				.header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, method)
				.header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "authorization,content-type,x-request-id");
	}

	@Test
	void thePagesKeepTheirOwnChain() throws Exception {
		mockMvc.perform(get("/login")).andExpect(status().isOk());
		mockMvc.perform(get("/")).andExpect(redirectedUrl("/login"));
	}
}
