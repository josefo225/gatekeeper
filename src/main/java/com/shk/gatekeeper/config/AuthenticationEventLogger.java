package com.shk.gatekeeper.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authentication.event.AbstractAuthenticationFailureEvent;
import org.springframework.security.authentication.event.InteractiveAuthenticationSuccessEvent;
import org.springframework.stereotype.Component;

/**
 * Logs the login form's results as security events, with ids only: never the email typed
 * (it is personal data, and for a failed login it may not even belong to the person trying).
 * Also counts them for monitoring: {@code gatekeeper.login.attempts} with the tag
 * {@code result} = {@code success} / {@code failure} (Prometheus:
 * {@code gatekeeper_login_attempts_total}); a rise in failures means someone is guessing.
 */
@Component
public class AuthenticationEventLogger {

	private static final Logger log = LoggerFactory.getLogger(AuthenticationEventLogger.class);

	static final String ATTEMPTS_METER = "gatekeeper.login.attempts";

	private final Counter successes;
	private final Counter failures;

	public AuthenticationEventLogger(MeterRegistry meterRegistry) {
		successes = attempts(meterRegistry, "success");
		failures = attempts(meterRegistry, "failure");
	}

	private static Counter attempts(MeterRegistry meterRegistry, String result) {
		return Counter.builder(ATTEMPTS_METER)
				.description("Logins with email and password on the login form")
				.tag("result", result)
				.register(meterRegistry);
	}

	/** Published only by the login form, so it is one line per real login. */
	@EventListener
	void onLoginSucceeded(InteractiveAuthenticationSuccessEvent event) {
		// The authenticated name is the user's id (see UserService.loadUserByUsername).
		log.info("Login succeeded: userId={}", event.getAuthentication().getName());
		successes.increment();
	}

	@EventListener
	void onLoginFailed(AbstractAuthenticationFailureEvent event) {
		// Only email + password attempts; the name in them is the email typed, never logged.
		if (event.getAuthentication() instanceof UsernamePasswordAuthenticationToken) {
			log.info("Login failed: reason={}", event.getException().getClass().getSimpleName());
			failures.increment();
		}
	}
}
