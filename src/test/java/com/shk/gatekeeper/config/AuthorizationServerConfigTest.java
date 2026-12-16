package com.shk.gatekeeper.config;

import static org.hamcrest.Matchers.hasItem;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import java.util.UUID;
import java.util.Optional;
import java.util.List;
import java.util.ArrayList;

import org.junit.jupiter.api.Test;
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
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationConsentService;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.settings.ClientSettings;
import org.springframework.security.oauth2.server.authorization.settings.TokenSettings;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.SecurityContext;
import com.shk.gatekeeper.controller.page.LoginController;
import com.shk.gatekeeper.controller.page.AccessPendingController;
import com.shk.gatekeeper.mapper.UserMapper;
import com.shk.gatekeeper.repository.UserRepository;
import com.shk.gatekeeper.service.AccessService;
import com.shk.gatekeeper.service.AccessService.ClientAccess;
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
@TestPropertySource(properties = "gatekeeper.cors.allowed-origins=http://localhost:5173")
class AuthorizationServerConfigTest {

	private static final UUID USER_ID = UUID.randomUUID();
	private static final String ISSUER = "http://localhost:8081";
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
				.redirectUri("https://oauth.pstmn.io/v1/callback")
				.postLogoutRedirectUri("https://oauth.pstmn.io/v1/callback")
				.scope(OidcScopes.OPENID)
				.scope(OidcScopes.PROFILE)
				.scope(OidcScopes.EMAIL)
				.clientSettings(ClientSettings.builder().requireProofKey(true).requireAuthorizationConsent(false).build())
				.tokenSettings(TokenSettings.builder().accessTokenTimeToLive(Duration.ofMinutes(10)).build())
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

	@Test
	void thePagesKeepTheirOwnChain() throws Exception {
		mockMvc.perform(get("/login")).andExpect(status().isOk());
		mockMvc.perform(get("/")).andExpect(redirectedUrl("/login"));
	}
}
