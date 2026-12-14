package com.shk.gatekeeper.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.web.filter.CommonsRequestLoggingFilter;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Extra logging for local development only (profile {@code local}, set by {@code bootRun}):
 * logs each request's query string and body at DEBUG (enabled by
 * {@code logging.level.com.shk.gatekeeper=DEBUG} in {@code application-local.properties}).
 * Never active in production, where bodies must not be logged.
 * <p>
 * Even locally, requests that carry secrets are never logged: the login and signup pages,
 * anything about a password, and the OAuth2/OIDC endpoints (authorization codes, PKCE verifiers,
 * client secrets, tokens; the ID token sent to /connect/logout; userinfo).
 */
@Configuration
@Profile("local")
public class LocalLoggingConfig {

	@Bean
	RequestBodyLoggingFilter requestBodyLoggingFilter() {
		RequestBodyLoggingFilter filter = new RequestBodyLoggingFilter();
		filter.setIncludeQueryString(true);
		filter.setIncludePayload(true);
		filter.setMaxPayloadLength(10_000);
		return filter;
	}

	/** Whether a request to this path can carry secrets, so it must never be logged. */
	static boolean isSensitive(String path) {
		return path.startsWith("/login") || path.startsWith("/signup") || path.startsWith("/oauth2/")
				|| path.startsWith("/connect/") || path.startsWith("/userinfo")
				|| path.toLowerCase().contains("password");
	}

	/** Spring's request logging filter, skipping the sensitive paths. */
	static class RequestBodyLoggingFilter extends CommonsRequestLoggingFilter {

		@Override
		protected boolean shouldLog(HttpServletRequest request) {
			return !isSensitive(request.getRequestURI()) && super.shouldLog(request);
		}
	}
}
