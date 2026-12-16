package com.shk.gatekeeper.config;

import java.util.HashMap;
import java.util.Map;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.core.endpoint.OAuth2ParameterNames;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2ClientAuthenticationToken;
import org.springframework.security.web.authentication.AuthenticationConverter;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Reads a public client (only a {@code client_id}, no secret) from a refresh request
 * ({@code POST /oauth2/token} with {@code grant_type=refresh_token}) or a revocation request
 * ({@code POST /oauth2/revoke}). Spring's own public client authentication only accepts the
 * code exchange with PKCE. Requests with any client credentials are left to Spring's
 * converters. {@link PublicClientAuthenticationProvider} checks the client.
 */
public class PublicClientAuthenticationConverter implements AuthenticationConverter {

	static final String TOKEN_ENDPOINT = "/oauth2/token";
	static final String REVOCATION_ENDPOINT = "/oauth2/revoke";

	@Override
	public Authentication convert(HttpServletRequest request) {
		if (!HttpMethod.POST.matches(request.getMethod()) || hasClientCredentials(request)
				|| !(isRefresh(request) || isRevocation(request))) {
			return null;
		}
		String[] clientIds = request.getParameterValues(OAuth2ParameterNames.CLIENT_ID);
		if (clientIds == null || clientIds.length != 1 || clientIds[0].isBlank()) {
			throw new OAuth2AuthenticationException(OAuth2ErrorCodes.INVALID_REQUEST);
		}
		Map<String, Object> parameters = new HashMap<>();
		request.getParameterMap().forEach((name, values) -> {
			if (!OAuth2ParameterNames.CLIENT_ID.equals(name)) {
				parameters.put(name, values.length == 1 ? values[0] : values);
			}
		});
		return new OAuth2ClientAuthenticationToken(clientIds[0], ClientAuthenticationMethod.NONE, null, parameters);
	}

	private static boolean isRefresh(HttpServletRequest request) {
		return TOKEN_ENDPOINT.equals(path(request)) && AuthorizationGrantType.REFRESH_TOKEN.getValue()
				.equals(request.getParameter(OAuth2ParameterNames.GRANT_TYPE));
	}

	private static boolean isRevocation(HttpServletRequest request) {
		return REVOCATION_ENDPOINT.equals(path(request));
	}

	private static boolean hasClientCredentials(HttpServletRequest request) {
		return request.getHeader(HttpHeaders.AUTHORIZATION) != null
				|| request.getParameter(OAuth2ParameterNames.CLIENT_SECRET) != null
				|| request.getParameter(OAuth2ParameterNames.CLIENT_ASSERTION) != null;
	}

	private static String path(HttpServletRequest request) {
		return request.getRequestURI().substring(request.getContextPath().length());
	}
}
