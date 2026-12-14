package com.shk.gatekeeper.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;

import com.shk.gatekeeper.service.AccessService;
import com.shk.gatekeeper.service.AccessService.ClientAccess;

@ExtendWith(MockitoExtension.class)
class AccessPendingFilterTest {

	private static final UUID USER_ID = UUID.randomUUID();
	private static final RegisteredClient CLIENT = RegisteredClient.withId("client-internal-id")
			.clientId("mybudget-web")
			.authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
			.redirectUri("http://localhost:5173/callback")
			.build();

	@Mock
	private RegisteredClientRepository registeredClientRepository;

	@Mock
	private AccessService accessService;

	private final MockHttpServletResponse response = new MockHttpServletResponse();
	private final MockFilterChain chain = new MockFilterChain();

	@AfterEach
	void clearContext() {
		SecurityContextHolder.clearContext();
	}

	@Test
	void aUserWithAccessGoesOnToTheAuthorizationEndpoint() throws Exception {
		logIn(USER_ID.toString());
		when(registeredClientRepository.findByClientId("mybudget-web")).thenReturn(CLIENT);
		when(accessService.findAccess(USER_ID, "client-internal-id"))
				.thenReturn(Optional.of(new ClientAccess("mybudget", new ArrayList<>(List.of("USER")))));

		filter().doFilter(authorize("mybudget-web"), response, chain);

		assertPassedThrough();
	}

	@Test
	void aUserWithoutAccessGoesToTheWaitingPageAndGetsNoCode() throws Exception {
		logIn(USER_ID.toString());
		when(registeredClientRepository.findByClientId("mybudget-web")).thenReturn(CLIENT);
		when(accessService.findAccess(USER_ID, "client-internal-id")).thenReturn(Optional.empty());

		filter().doFilter(authorize("mybudget-web"), response, chain);

		assertThat(response.getRedirectedUrl()).isEqualTo("/access-pending");
		assertThat(chain.getRequest()).isNull();
	}

	@Test
	void aUserNotLoggedInYetGoesOnToSpringWhichAsksForTheLogin() throws Exception {
		SecurityContextHolder.getContext().setAuthentication(new AnonymousAuthenticationToken("key", "anonymousUser",
				AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS")));

		filter().doFilter(authorize("mybudget-web"), response, chain);

		assertPassedThrough();
		verifyNoInteractions(registeredClientRepository, accessService);
	}

	@Test
	void anUnknownOrMissingClientIsLeftToSpring() throws Exception {
		logIn(USER_ID.toString());

		filter().doFilter(authorize("unknown"), response, chain);
		filter().doFilter(authorize(null), new MockHttpServletResponse(), new MockFilterChain());

		assertPassedThrough();
		verifyNoInteractions(accessService);
	}

	@Test
	void aClientWithoutAnApplicationIsLeftToTheTokenEndpoint() throws Exception {
		logIn(USER_ID.toString());
		when(registeredClientRepository.findByClientId("mybudget-web")).thenReturn(CLIENT);
		when(accessService.findAccess(any(), any())).thenThrow(new OAuth2AuthenticationException(OAuth2ErrorCodes.INVALID_CLIENT));

		filter().doFilter(authorize("mybudget-web"), response, chain);

		assertPassedThrough();
	}

	@Test
	void aPrincipalThatIsNotAUserIdIsLeftToSpring() throws Exception {
		logIn("not-a-uuid");
		when(registeredClientRepository.findByClientId("mybudget-web")).thenReturn(CLIENT);

		filter().doFilter(authorize("mybudget-web"), response, chain);

		assertPassedThrough();
		verifyNoInteractions(accessService);
	}

	@Test
	void otherPathsAreNotChecked() throws Exception {
		logIn(USER_ID.toString());
		MockHttpServletRequest token = new MockHttpServletRequest("POST", "/oauth2/token");
		token.setServletPath("/oauth2/token");
		token.setParameter("client_id", "mybudget-web");

		filter().doFilter(token, response, chain);

		assertPassedThrough();
		verifyNoInteractions(registeredClientRepository, accessService);
	}

	private AccessPendingFilter filter() {
		return new AccessPendingFilter(registeredClientRepository, accessService);
	}

	private static MockHttpServletRequest authorize(String clientId) {
		MockHttpServletRequest request = new MockHttpServletRequest("GET", "/oauth2/authorize");
		request.setServletPath("/oauth2/authorize");
		if (clientId != null) {
			request.setParameter("client_id", clientId);
		}
		return request;
	}

	private static void logIn(String name) {
		Authentication authentication = UsernamePasswordAuthenticationToken.authenticated(name, null, List.of());
		SecurityContextHolder.getContext().setAuthentication(authentication);
	}

	private void assertPassedThrough() {
		assertThat(chain.getRequest()).isNotNull();
		assertThat(response.getRedirectedUrl()).isNull();
	}
}
