package com.shk.gatekeeper.config;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.security.autoconfigure.actuate.web.servlet.EndpointRequest;
import org.springframework.boot.security.autoconfigure.web.servlet.PathRequest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.JwtAudienceValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.oauth2.server.resource.web.BearerTokenAuthenticationEntryPoint;
import org.springframework.security.oauth2.server.resource.web.access.BearerTokenAccessDeniedHandler;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;

import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.SecurityContext;
import com.shk.gatekeeper.service.UserService;

/**
 * Who can open what, and how users log in.
 * <p>
 * <b>gatekeeper's own API</b> ({@code /api/v1/**}) is a resource server: every request carries
 * an access token issued by gatekeeper for the {@code gatekeeper} application ({@code aud}).
 * Its {@code roles} claim (the user's roles in gatekeeper) become {@code ROLE_*} authorities.
 * No session, no CSRF (the token is sent in a header, never by the browser on its own). 401 and
 * 403 are Problem Details from {@code GlobalExceptionHandler}.
 * <p>
 * <b>Pages:</b> users log in on gatekeeper's own login page (Spring Security's form login); the
 * session lives in a cookie on gatekeeper's domain. CSRF protection stays on: every form carries
 * the token (Thymeleaf adds it). Spring checks the password with {@code UserService} as the user
 * lookup and gives the same error for an unknown email, a wrong password and an inactive user.
 */
@Configuration
public class SecurityConfig {

	/** The application whose tokens the API accepts ({@code aud}). */
	static final String GATEKEEPER_APPLICATION = "gatekeeper";

	/** gatekeeper's API; after the OAuth2 endpoints (AuthorizationServerConfig), before the pages. */
	@Bean
	@Order(2)
	SecurityFilterChain apiSecurityFilterChain(HttpSecurity http, JWKSource<SecurityContext> jwkSource,
			@Value("${spring.security.oauth2.authorizationserver.issuer}") String issuer,
			@Qualifier("handlerExceptionResolver") HandlerExceptionResolver exceptionResolver) throws Exception {
		BearerTokenAuthenticationEntryPoint bearerEntryPoint = new BearerTokenAuthenticationEntryPoint();
		BearerTokenAccessDeniedHandler bearerAccessDenied = new BearerTokenAccessDeniedHandler();
		http
				.securityMatcher("/api/v1/**")
				// The admin UI calls the API from its own origin (rules in AuthorizationServerConfig).
				.cors(Customizer.withDefaults())
				.authorizeHttpRequests(auth -> auth
						// The signed-in user's own data: any valid token.
						.requestMatchers("/api/v1/me", "/api/v1/me/**").authenticated()
						// Everything else is administration (closed by default).
						.anyRequest().hasRole("ADMIN"))
				.oauth2ResourceServer(resourceServer -> resourceServer
						.jwt(jwt -> jwt
								.decoder(apiJwtDecoder(jwkSource, issuer))
								.jwtAuthenticationConverter(rolesConverter()))
						// Spring's standard WWW-Authenticate header, then the Problem Details body.
						.authenticationEntryPoint((request, response, ex) -> {
							bearerEntryPoint.commence(request, response, ex);
							exceptionResolver.resolveException(request, response, null, ex);
						})
						.accessDeniedHandler((request, response, ex) -> {
							bearerAccessDenied.handle(request, response, ex);
							exceptionResolver.resolveException(request, response, null, ex);
						}))
				.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
				.csrf(AbstractHttpConfigurer::disable)
				.requestCache(cache -> cache.disable());
		return http.build();
	}

	/** Everything that is neither an OAuth2 endpoint nor the API: pages and form login. */
	@Bean
	@Order(3)
	SecurityFilterChain securityFilterChain(HttpSecurity http, UserService userService) throws Exception {
		http
				.authorizeHttpRequests(auth -> auth
						// The actuator runs on its own private port (8091), never exposed publicly.
						.requestMatchers(EndpointRequest.toAnyEndpoint()).permitAll()
						.requestMatchers(PathRequest.toStaticResources().atCommonLocations()).permitAll()
						.requestMatchers("/login", "/signup", "/error").permitAll()
						// API description: only enabled in the local profile (404 elsewhere).
						.requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()
						.anyRequest().authenticated())
				.formLogin(form -> form
						.loginPage("/login")
						.usernameParameter("email"))
				// A temporary password (after an admin's reset) must be changed before anything else.
				.addFilterAfter(new PasswordChangeFilter(userService), AuthorizationFilter.class);
		return http.build();
	}

	/** bcrypt by default; the stored hash says which algorithm made it ({bcrypt}...). */
	@Bean
	PasswordEncoder passwordEncoder() {
		return PasswordEncoderFactories.createDelegatingPasswordEncoder();
	}

	/**
	 * Checks the signature (gatekeeper's own key), {@code exp}/{@code nbf}, {@code iss} and that
	 * {@code aud} contains {@code gatekeeper}: tokens issued for other apps are refused.
	 * <p>
	 * Not a bean on purpose: a {@code JwtDecoder} bean would also replace the one {@code userinfo}
	 * uses, which must accept every app's tokens.
	 */
	static JwtDecoder apiJwtDecoder(JWKSource<SecurityContext> jwkSource, String issuer) {
		NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSource(jwkSource).build();
		decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
				JwtValidators.createDefaultWithIssuer(issuer),
				new JwtAudienceValidator(GATEKEEPER_APPLICATION)));
		return decoder;
	}

	/** The {@code roles} claim as {@code ROLE_*} authorities; the name is {@code sub} (the user id). */
	static JwtAuthenticationConverter rolesConverter() {
		JwtGrantedAuthoritiesConverter authorities = new JwtGrantedAuthoritiesConverter();
		authorities.setAuthoritiesClaimName("roles");
		authorities.setAuthorityPrefix("ROLE_");
		JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
		converter.setJwtGrantedAuthoritiesConverter(authorities);
		return converter;
	}
}
