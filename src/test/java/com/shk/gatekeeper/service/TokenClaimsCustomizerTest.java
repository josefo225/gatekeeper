package com.shk.gatekeeper.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.jackson.SecurityJacksonModules;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.oidc.OidcScopes;
import org.springframework.security.oauth2.core.oidc.endpoint.OidcParameterNames;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.token.JwtEncodingContext;
import org.springframework.test.util.ReflectionTestUtils;

import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import com.shk.gatekeeper.entity.Application;
import com.shk.gatekeeper.entity.User;
import com.shk.gatekeeper.entity.UserAccess;
import com.shk.gatekeeper.repository.ApplicationRepository;
import com.shk.gatekeeper.repository.UserAccessRepository;
import com.shk.gatekeeper.repository.UserRepository;

@ExtendWith(MockitoExtension.class)
class TokenClaimsCustomizerTest {

	private static final UUID USER_ID = UUID.randomUUID();
	private static final RegisteredClient CLIENT = RegisteredClient.withId("client-internal-id")
			.clientId("mybudget-web")
			.authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
			.redirectUri("http://localhost:5173/callback")
			.build();

	@Mock
	private ApplicationRepository applicationRepository;

	@Mock
	private UserAccessRepository userAccessRepository;

	@Mock
	private UserRepository userRepository;

	@InjectMocks
	private TokenClaimsCustomizer customizer;

	@Test
	void accessTokenAudienceIsTheApplicationCodeAndRolesAreTheUsersRolesThere() {
		when(applicationRepository.findByRegisteredClientId("client-internal-id")).thenReturn(Optional.of(mybudget()));
		when(userAccessRepository.findByUserIdAndApplicationId(USER_ID, 7L)).thenReturn(Optional.of(access("USER", "OWNER")));
		JwtEncodingContext context = context(OAuth2TokenType.ACCESS_TOKEN, Set.of(OidcScopes.OPENID));

		customizer.customize(context);

		JwtClaimsSet claims = context.getClaims().build();
		assertThat(claims.getAudience()).containsExactly("mybudget");
		assertThat(claims.getClaimAsStringList("roles")).containsExactly("USER", "OWNER");
	}

	@Test
	void accessTokenOfAUserWithoutAGrantHasNoRoles() {
		when(applicationRepository.findByRegisteredClientId("client-internal-id")).thenReturn(Optional.of(mybudget()));
		when(userAccessRepository.findByUserIdAndApplicationId(USER_ID, 7L)).thenReturn(Optional.empty());
		JwtEncodingContext context = context(OAuth2TokenType.ACCESS_TOKEN, Set.of(OidcScopes.OPENID));

		customizer.customize(context);

		JwtClaimsSet claims = context.getClaims().build();
		assertThat(claims.getAudience()).containsExactly("mybudget");
		assertThat(claims.getClaimAsStringList("roles")).isEmpty();
	}

	@Test
	void aClientWithoutAnApplicationGetsNoToken() {
		when(applicationRepository.findByRegisteredClientId("client-internal-id")).thenReturn(Optional.empty());

		assertThatThrownBy(() -> customizer.customize(context(OAuth2TokenType.ACCESS_TOKEN, Set.of(OidcScopes.OPENID))))
				.isInstanceOf(OAuth2AuthenticationException.class)
				.extracting(e -> ((OAuth2AuthenticationException) e).getError().getErrorCode())
				.isEqualTo("invalid_client");
	}

	@Test
	void idTokenHasEmailAndNameForTheirScopesAndKeepsTheClientAsAudience() {
		when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user()));
		JwtEncodingContext context = context(new OAuth2TokenType(OidcParameterNames.ID_TOKEN),
				Set.of(OidcScopes.OPENID, OidcScopes.EMAIL, OidcScopes.PROFILE));

		customizer.customize(context);

		JwtClaimsSet claims = context.getClaims().build();
		assertThat(claims.getClaimAsString("email")).isEqualTo("ana@example.com");
		assertThat(claims.getClaimAsString("name")).isEqualTo("Ana");
		assertThat(claims.getAudience()).containsExactly("mybudget-web");
		assertThat(claims.hasClaim("roles")).isFalse();
	}

	@Test
	void idTokenWithoutEmailAndProfileScopesHasNoPersonalData() {
		when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user()));
		JwtEncodingContext context = context(new OAuth2TokenType(OidcParameterNames.ID_TOKEN), Set.of(OidcScopes.OPENID));

		customizer.customize(context);

		JwtClaimsSet claims = context.getClaims().build();
		assertThat(claims.hasClaim("email")).isFalse();
		assertThat(claims.hasClaim("name")).isFalse();
	}

	@Test
	void otherTokensAreNotChanged() {
		JwtEncodingContext context = context(OAuth2TokenType.REFRESH_TOKEN, Set.of(OidcScopes.OPENID));

		customizer.customize(context);

		assertThat(context.getClaims().build().getClaims()).containsOnlyKeys("sub", "aud", "exp");
		verifyNoInteractions(applicationRepository, userAccessRepository, userRepository);
	}

	@Test
	void accessTokenClaimsSurviveSpringsJsonStorage() {
		when(applicationRepository.findByRegisteredClientId("client-internal-id")).thenReturn(Optional.of(mybudget()));
		when(userAccessRepository.findByUserIdAndApplicationId(USER_ID, 7L)).thenReturn(Optional.of(access("USER")));
		JwtEncodingContext withGrant = context(OAuth2TokenType.ACCESS_TOKEN, Set.of(OidcScopes.OPENID));
		customizer.customize(withGrant);

		Map<String, Object> stored = storeAndReadBack(withGrant.getClaims().build().getClaims());

		assertThat(stored.get("aud")).isEqualTo(List.of("mybudget"));
		assertThat(stored.get("roles")).isEqualTo(List.of("USER"));
	}

	@Test
	void accessTokenClaimsWithoutAGrantSurviveSpringsJsonStorage() {
		when(applicationRepository.findByRegisteredClientId("client-internal-id")).thenReturn(Optional.of(mybudget()));
		when(userAccessRepository.findByUserIdAndApplicationId(USER_ID, 7L)).thenReturn(Optional.empty());
		JwtEncodingContext withoutGrant = context(OAuth2TokenType.ACCESS_TOKEN, Set.of(OidcScopes.OPENID));
		customizer.customize(withoutGrant);

		assertThat(storeAndReadBack(withoutGrant.getClaims().build().getClaims()).get("roles")).isEqualTo(List.of());
	}

	/** Proves the storage check above catches the problem: the JDK's immutable lists are refused. */
	@Test
	void jdkImmutableListsDoNotSurviveSpringsJsonStorage() {
		assertThatThrownBy(() -> storeAndReadBack(Map.of("roles", List.of("USER"))))
				.isInstanceOf(JacksonException.class);
	}

	/**
	 * What JdbcOAuth2AuthorizationService does with a token's claims: written as JSON with
	 * Spring Security's Jackson modules (type info, allowlist) and read back when the
	 * authorization is loaded (code reuse check, userinfo, logout, refresh).
	 */
	private static Map<String, Object> storeAndReadBack(Map<String, Object> claims) {
		JsonMapper storage = JsonMapper.builder()
				.addModules(SecurityJacksonModules.getModules(TokenClaimsCustomizerTest.class.getClassLoader()))
				.build();
		Map<String, Object> metadata = new HashMap<>();
		metadata.put("metadata.token.claims", new LinkedHashMap<>(claims));
		String json = storage.writeValueAsString(metadata);
		Map<String, Object> read = storage.readValue(json, new TypeReference<Map<String, Object>>() { });
		@SuppressWarnings("unchecked")
		Map<String, Object> readClaims = (Map<String, Object>) read.get("metadata.token.claims");
		return readClaims;
	}

	private static JwtEncodingContext context(OAuth2TokenType tokenType, Set<String> scopes) {
		JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
				.subject(USER_ID.toString())
				.audience(List.of("mybudget-web"))
				.expiresAt(Instant.now().plus(Duration.ofMinutes(10)));
		return JwtEncodingContext.with(JwsHeader.with(SignatureAlgorithm.RS256), claims)
				.registeredClient(CLIENT)
				.principal(UsernamePasswordAuthenticationToken.authenticated(USER_ID.toString(), null, List.of()))
				.authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
				.authorizedScopes(scopes)
				.tokenType(tokenType)
				.build();
	}

	private static Application mybudget() {
		Application application = new Application();
		ReflectionTestUtils.setField(application, "id", 7L);
		application.setCode("mybudget");
		return application;
	}

	private static UserAccess access(String... roles) {
		UserAccess access = new UserAccess();
		access.setUserId(USER_ID);
		access.setApplicationId(7L);
		access.setRoles(List.of(roles));
		return access;
	}

	private static User user() {
		User user = new User();
		user.setId(USER_ID);
		user.setEmail("ana@example.com");
		user.setName("Ana");
		return user;
	}
}
