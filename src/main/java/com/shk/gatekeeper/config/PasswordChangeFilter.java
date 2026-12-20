package com.shk.gatekeeper.config;

import java.io.IOException;
import java.util.Set;
import java.util.UUID;

import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.savedrequest.HttpSessionRequestCache;
import org.springframework.security.web.savedrequest.RequestCache;
import org.springframework.web.filter.OncePerRequestFilter;

import com.shk.gatekeeper.service.UserService;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Sends a logged-in user who must change their password (after an admin's reset) to the
 * "change password" page before anything else, remembering where they were going (e.g. the
 * authorization request of an app), so they continue there afterwards.
 * <p>
 * The flag is read from the database on every request of a login session, so a reset also
 * applies to sessions that were already open. Only form-login sessions are checked: API and
 * token requests carry tokens, and no token is issued while the flag is set ({@code AccessService}).
 * Used in the OAuth2 chain (before the authorization endpoint) and in the pages chain.
 */
public class PasswordChangeFilter extends OncePerRequestFilter {

	public static final String CHANGE_PASSWORD_PATH = "/change-password";

	/**
	 * What a user who must change their password can still open. The browser asks for the icons on
	 * its own: redirecting them would also save them as the page to continue to.
	 */
	private static final Set<String> ALLOWED_PATHS = Set.of(CHANGE_PASSWORD_PATH, "/logout", "/connect/logout", "/error",
			"/favicon.svg", "/favicon.ico");

	private final UserService userService;
	private final RequestCache requestCache = new HttpSessionRequestCache();

	public PasswordChangeFilter(UserService userService) {
		this.userService = userService;
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		if (!isAllowed(request) && mustChangePassword()) {
			if (HttpMethod.GET.matches(request.getMethod())) {
				requestCache.saveRequest(request, response);
			}
			response.sendRedirect(request.getContextPath() + CHANGE_PASSWORD_PATH);
			return;
		}
		chain.doFilter(request, response);
	}

	private static boolean isAllowed(HttpServletRequest request) {
		String path = request.getRequestURI().substring(request.getContextPath().length());
		return ALLOWED_PATHS.contains(path) || path.startsWith("/css/");
	}

	private boolean mustChangePassword() {
		Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
		if (!(authentication instanceof UsernamePasswordAuthenticationToken) || !authentication.isAuthenticated()) {
			return false;
		}
		try {
			return userService.isPasswordChangeRequired(UUID.fromString(authentication.getName()));
		} catch (IllegalArgumentException e) {
			// Not one of our users (the name is always a user id).
			return false;
		}
	}
}
