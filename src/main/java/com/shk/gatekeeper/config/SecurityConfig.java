package com.shk.gatekeeper.config;

import org.springframework.boot.security.autoconfigure.actuate.web.servlet.EndpointRequest;
import org.springframework.boot.security.autoconfigure.web.servlet.PathRequest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Who can open what, and how users log in.
 * <p>
 * Users log in on gatekeeper's own login page (Spring Security's form login); the session
 * lives in a cookie on gatekeeper's domain. CSRF protection stays on: every form carries the
 * token (Thymeleaf adds it). Spring checks the password with {@code UserService} as the user
 * lookup and gives the same error for an unknown email, a wrong password and an inactive user.
 */
@Configuration
public class SecurityConfig {

	/** Everything that isn't an OAuth2 endpoint (those come first: AuthorizationServerConfig). */
	@Bean
	@Order(2)
	SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
		http
				.authorizeHttpRequests(auth -> auth
						// The actuator runs on its own private port (8091), never exposed publicly.
						.requestMatchers(EndpointRequest.toAnyEndpoint()).permitAll()
						.requestMatchers(PathRequest.toStaticResources().atCommonLocations()).permitAll()
						.requestMatchers("/login", "/signup", "/error").permitAll()
						// TEMPORARY: everything else needs a logged-in user. The API
						// (/api/v1/**) gets token-based protection in the "Own API protection
						// and me" feature.
						.anyRequest().authenticated())
				.formLogin(form -> form
						.loginPage("/login")
						.usernameParameter("email"));
		return http.build();
	}

	/** bcrypt by default; the stored hash says which algorithm made it ({bcrypt}...). */
	@Bean
	PasswordEncoder passwordEncoder() {
		return PasswordEncoderFactories.createDelegatingPasswordEncoder();
	}
}
