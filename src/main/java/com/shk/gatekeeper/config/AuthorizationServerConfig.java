package com.shk.gatekeeper.config;

import java.util.List;
import java.util.Set;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.oauth2.server.authorization.JdbcOAuth2AuthorizationConsentService;
import org.springframework.security.oauth2.server.authorization.JdbcOAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationConsentService;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.client.JdbcRegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.oauth2.core.OAuth2Token;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.server.authorization.token.DelegatingOAuth2TokenGenerator;
import org.springframework.security.oauth2.server.authorization.token.JwtEncodingContext;
import org.springframework.security.oauth2.server.authorization.token.JwtGenerator;
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenCustomizer;
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenGenerator;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.security.oauth2.server.authorization.web.OAuth2AuthorizationEndpointFilter;
import org.springframework.security.web.util.matcher.MediaTypeRequestMatcher;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.SecurityContext;
import com.shk.gatekeeper.service.AccessService;
import com.shk.gatekeeper.service.UserService;

/**
 * gatekeeper as an OAuth 2.1 / OpenID Connect authorization server (Spring Authorization
 * Server): authorization code + PKCE, OIDC discovery, {@code userinfo}, RP-initiated logout
 * ({@code /connect/logout}), JWKS. Its endpoints keep their standard paths and error format.
 * <p>
 * Registered clients, authorizations (codes and tokens) and consents are stored in Spring's
 * own tables. The issuer comes from {@code spring.security.oauth2.authorizationserver.issuer};
 * the signing key from {@link JwkConfig}; the token claims from {@code TokenClaimsCustomizer}.
 * The login itself is the pages' form login ({@link SecurityConfig}).
 */
@Configuration
public class AuthorizationServerConfig {

	/** The OAuth2/OIDC endpoints only; runs before the pages' chain. */
	@Bean
	@Order(1)
	SecurityFilterChain authorizationServerSecurityFilterChain(HttpSecurity http,
			RegisteredClientRepository registeredClientRepository, AccessService accessService, UserService userService)
			throws Exception {
		http
				.oauth2AuthorizationServer(authorizationServer -> {
					http.securityMatcher(authorizationServer.getEndpointsMatcher());
					authorizationServer.oidc(Customizer.withDefaults());
					// Public clients (no secret) refresh and revoke with only their client_id.
					authorizationServer.clientAuthentication(clientAuthentication -> clientAuthentication
							.authenticationConverter(new PublicClientAuthenticationConverter())
							.authenticationProvider(new PublicClientAuthenticationProvider(registeredClientRepository)));
				})
				.authorizeHttpRequests(auth -> auth.anyRequest().authenticated())
				// userinfo is called with the access token.
				.oauth2ResourceServer(resourceServer -> resourceServer.jwt(Customizer.withDefaults()))
				// Browser apps call the token endpoint (and userinfo, revoke) from their origin.
				.cors(Customizer.withDefaults())
				// A logged-in user must first change a temporary password, then, without access to the
				// app, sees the "waiting for access" page.
				.with(new LoginFlowConfigurer(new PasswordChangeFilter(userService),
						new AccessPendingFilter(registeredClientRepository, accessService)), Customizer.withDefaults())
				// A browser that isn't logged in yet goes to the login page, then back here.
				.exceptionHandling(exceptions -> exceptions.defaultAuthenticationEntryPointFor(
						new LoginUrlAuthenticationEntryPoint("/login"), htmlRequests()));
		return http.build();
	}

	/**
	 * Replaces Spring's default token generator, whose refresh token generator refuses public
	 * clients: Spring's {@link JwtGenerator} (access and ID tokens, with gatekeeper's claims) and
	 * {@link PublicClientRefreshTokenGenerator}. Spring's default also adds {@code cnf} claims for
	 * DPoP and mTLS-bound tokens, which gatekeeper doesn't use.
	 */
	@Bean
	OAuth2TokenGenerator<OAuth2Token> tokenGenerator(JWKSource<SecurityContext> jwkSource,
			OAuth2TokenCustomizer<JwtEncodingContext> tokenClaimsCustomizer) {
		JwtGenerator jwtGenerator = new JwtGenerator(new NimbusJwtEncoder(jwkSource));
		jwtGenerator.setJwtCustomizer(tokenClaimsCustomizer);
		return new DelegatingOAuth2TokenGenerator(jwtGenerator, new PublicClientRefreshTokenGenerator());
	}

	@Bean
	RegisteredClientRepository registeredClientRepository(JdbcOperations jdbcOperations) {
		return new JdbcRegisteredClientRepository(jdbcOperations);
	}

	@Bean
	OAuth2AuthorizationService authorizationService(JdbcOperations jdbcOperations,
			RegisteredClientRepository registeredClientRepository) {
		return new JdbcOAuth2AuthorizationService(jdbcOperations, registeredClientRepository);
	}

	@Bean
	OAuth2AuthorizationConsentService authorizationConsentService(JdbcOperations jdbcOperations,
			RegisteredClientRepository registeredClientRepository) {
		return new JdbcOAuth2AuthorizationConsentService(jdbcOperations, registeredClientRepository);
	}

	/**
	 * Only the configured app origins ({@code gatekeeper.cors.allowed-origins}), for the OAuth2
	 * endpoints (every web app) and gatekeeper's API (the admin UI), whose chains turn CORS on.
	 * Spring Security may also apply this bean to the pages' chain on its own. No cookies cross
	 * origins: apps send the code and tokens in the request itself.
	 */
	@Bean
	CorsConfigurationSource corsConfigurationSource(
			@Value("${gatekeeper.cors.allowed-origins:}") List<String> allowedOrigins) {
		CorsConfiguration cors = new CorsConfiguration();
		cors.setAllowedOrigins(allowedOrigins);
		cors.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE"));
		cors.setAllowedHeaders(List.of("Authorization", "Content-Type", RequestLoggingFilter.REQUEST_ID_HEADER));
		cors.setAllowCredentials(false);
		UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
		source.registerCorsConfiguration("/**", cors);
		return source;
	}

	private static MediaTypeRequestMatcher htmlRequests() {
		MediaTypeRequestMatcher matcher = new MediaTypeRequestMatcher(MediaType.TEXT_HTML);
		matcher.setIgnoredMediaTypes(Set.of(MediaType.ALL));
		return matcher;
	}

	/**
	 * Puts {@link PasswordChangeFilter} and then {@link AccessPendingFilter} right before Spring's
	 * authorization endpoint (filters at the same position keep the order they are added in).
	 * Spring adds its endpoint filters only when the chain is built, so this runs then too (after
	 * Spring's configurer, which was added first); adding the filters directly in the chain's
	 * method is too early to place them relative to the endpoint.
	 */
	static final class LoginFlowConfigurer extends AbstractHttpConfigurer<LoginFlowConfigurer, HttpSecurity> {

		private final PasswordChangeFilter passwordChangeFilter;
		private final AccessPendingFilter accessPendingFilter;

		LoginFlowConfigurer(PasswordChangeFilter passwordChangeFilter, AccessPendingFilter accessPendingFilter) {
			this.passwordChangeFilter = passwordChangeFilter;
			this.accessPendingFilter = accessPendingFilter;
		}

		@Override
		public void configure(HttpSecurity http) {
			http.addFilterBefore(passwordChangeFilter, OAuth2AuthorizationEndpointFilter.class);
			http.addFilterBefore(accessPendingFilter, OAuth2AuthorizationEndpointFilter.class);
		}
	}
}
