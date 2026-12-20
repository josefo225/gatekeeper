package com.shk.gatekeeper.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.savedrequest.HttpSessionRequestCache;

import com.shk.gatekeeper.service.UserService;

class PasswordChangeFilterTest {

	private static final UUID USER_ID = UUID.randomUUID();

	private final UserService userService = mock(UserService.class);
	private final PasswordChangeFilter filter = new PasswordChangeFilter(userService);

	@AfterEach
	void clearContext() {
		SecurityContextHolder.clearContext();
	}

	@Test
	void aUserWhoMustChangeTheirPasswordGoesToTheChangePageAndTheRequestIsSaved() throws Exception {
		loggedIn();
		when(userService.isPasswordChangeRequired(USER_ID)).thenReturn(true);
		MockHttpServletRequest request = new MockHttpServletRequest("GET", "/oauth2/authorize");
		request.setQueryString("client_id=postman");
		MockHttpServletResponse response = new MockHttpServletResponse();
		MockFilterChain chain = new MockFilterChain();

		filter.doFilter(request, response, chain);

		assertThat(response.getRedirectedUrl()).isEqualTo("/change-password");
		assertThat(chain.getRequest()).isNull();
		assertThat(new HttpSessionRequestCache().getRequest(request, response).getRedirectUrl())
				.contains("/oauth2/authorize?client_id=postman");
	}

	@Test
	void aPostIsRedirectedButNotSaved() throws Exception {
		loggedIn();
		when(userService.isPasswordChangeRequired(USER_ID)).thenReturn(true);
		MockHttpServletRequest request = new MockHttpServletRequest("POST", "/");
		MockHttpServletResponse response = new MockHttpServletResponse();

		filter.doFilter(request, response, new MockFilterChain());

		assertThat(response.getRedirectedUrl()).isEqualTo("/change-password");
		assertThat(new HttpSessionRequestCache().getRequest(request, response)).isNull();
	}

	@Test
	void theChangePageLogoutStylesAndIconsStayOpen() throws Exception {
		loggedIn();
		for (String path : new String[] { "/change-password", "/logout", "/connect/logout", "/error", "/css/gatekeeper.css",
				"/favicon.svg", "/favicon.ico" }) {
			MockFilterChain chain = new MockFilterChain();
			filter.doFilter(new MockHttpServletRequest("GET", path), new MockHttpServletResponse(), chain);
			assertThat(chain.getRequest()).as(path).isNotNull();
		}
		verifyNoInteractions(userService);
	}

	@Test
	void otherUsersContinue() throws Exception {
		loggedIn();
		when(userService.isPasswordChangeRequired(USER_ID)).thenReturn(false);
		MockFilterChain chain = new MockFilterChain();

		filter.doFilter(new MockHttpServletRequest("GET", "/"), new MockHttpServletResponse(), chain);

		assertThat(chain.getRequest()).isNotNull();
		verify(userService).isPasswordChangeRequired(USER_ID);
	}

	@Test
	void requestsWithoutALoginSessionContinueWithoutAnyLookup() throws Exception {
		MockFilterChain anonymous = new MockFilterChain();
		filter.doFilter(new MockHttpServletRequest("GET", "/"), new MockHttpServletResponse(), anonymous);
		assertThat(anonymous.getRequest()).isNotNull();

		Jwt jwt = Jwt.withTokenValue("token").header("alg", "RS256").subject(USER_ID.toString()).build();
		SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
		MockFilterChain withToken = new MockFilterChain();
		filter.doFilter(new MockHttpServletRequest("GET", "/userinfo"), new MockHttpServletResponse(), withToken);
		assertThat(withToken.getRequest()).isNotNull();

		verifyNoInteractions(userService);
	}

	private static void loggedIn() {
		SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
				USER_ID.toString(), null, AuthorityUtils.NO_AUTHORITIES));
	}
}
