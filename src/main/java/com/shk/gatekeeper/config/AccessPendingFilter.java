package com.shk.gatekeeper.config;

import java.io.IOException;
import java.util.UUID;

import org.springframework.security.authentication.AuthenticationTrustResolver;
import org.springframework.security.authentication.AuthenticationTrustResolverImpl;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.endpoint.OAuth2ParameterNames;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.web.filter.OncePerRequestFilter;

import com.shk.gatekeeper.service.AccessService;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Sends a logged-in user who has no access to the client's application to the "waiting for
 * access" page, instead of letting the authorization endpoint send them back to the app with
 * a code (Spring's endpoint can only answer the app with an error, never show our own page).
 * This is also where a new user enters an application with a default role: {@link AccessService}
 * gives them the access, or asks an admin for it. The application comes from the registered client
 * and the role from the database, never from the request.
 * <p>
 * Not the security check, which is when tokens are issued
 * ({@code TokenClaimsCustomizer}; it never gives access). Everything else passes through to Spring unchanged: users
 * not logged in yet (they go to the login page and come back here), unknown clients and
 * clients without an application (Spring and the token endpoint answer those). It only ever
 * redirects to gatekeeper's own page.
 */
public class AccessPendingFilter extends OncePerRequestFilter {

	static final String AUTHORIZE_PATH = "/oauth2/authorize";
	static final String ACCESS_PENDING_PATH = "/access-pending";

	private final AuthenticationTrustResolver trustResolver = new AuthenticationTrustResolverImpl();
	private final RegisteredClientRepository registeredClientRepository;
	private final AccessService accessService;

	public AccessPendingFilter(RegisteredClientRepository registeredClientRepository, AccessService accessService) {
		this.registeredClientRepository = registeredClientRepository;
		this.accessService = accessService;
	}

	@Override
	protected boolean shouldNotFilter(HttpServletRequest request) {
		return !AUTHORIZE_PATH.equals(request.getRequestURI().substring(request.getContextPath().length()));
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		if (hasNoAccess(request)) {
			response.sendRedirect(request.getContextPath() + ACCESS_PENDING_PATH);
			return;
		}
		chain.doFilter(request, response);
	}

	private boolean hasNoAccess(HttpServletRequest request) {
		Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
		if (!trustResolver.isAuthenticated(authentication)) {
			return false;
		}
		String clientId = request.getParameter(OAuth2ParameterNames.CLIENT_ID);
		RegisteredClient client = clientId == null ? null : registeredClientRepository.findByClientId(clientId);
		if (client == null) {
			return false;
		}
		try {
			UUID userId = UUID.fromString(authentication.getName());
			return !accessService.enter(userId, client.getId());
		} catch (IllegalArgumentException | OAuth2AuthenticationException e) {
			// Not one of our users, or a client without an application: Spring decides.
			return false;
		}
	}
}
