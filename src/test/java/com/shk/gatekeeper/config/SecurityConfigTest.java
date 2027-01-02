package com.shk.gatekeeper.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.unauthenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Optional;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import com.shk.gatekeeper.controller.page.HomeController;
import com.shk.gatekeeper.controller.page.LoginController;
import com.shk.gatekeeper.controller.page.PasswordChangeController;
import com.shk.gatekeeper.controller.page.RoleRequestPageController;
import com.shk.gatekeeper.controller.page.SignupController;
import com.shk.gatekeeper.entity.User;
import com.shk.gatekeeper.mapper.UserMapper;
import com.shk.gatekeeper.repository.UserRepository;
import com.shk.gatekeeper.service.RoleRequestService;
import com.shk.gatekeeper.service.RoleRequestService.RoleOffer;
import com.shk.gatekeeper.service.RoleRequestService.State;
import com.shk.gatekeeper.service.UserService;

/**
 * Which pages are open, CSRF, and the login form, with the real pages rendered. The real
 * {@link UserService} is the user lookup (as in the app); only its repository is mocked, so
 * there is no database. Also the API's access rules (tokens from the {@code jwt()} helper;
 * the decoder itself is tested in {@link ApiJwtDecoderTest}). There are no API endpoints yet:
 * a request that passes security gets 404.
 */
@WebMvcTest(controllers = { LoginController.class, SignupController.class, HomeController.class,
		PasswordChangeController.class, RoleRequestPageController.class })
@Import({ SecurityConfig.class, UserService.class, CurrentUser.class, AuthorizationServerConfigTest.TestKey.class })
@TestPropertySource(properties = "spring.security.oauth2.authorizationserver.issuer=" + AuthorizationServerConfigTest.ISSUER)
class SecurityConfigTest {

	private static final UUID USER_ID = UUID.randomUUID();
	private static final String PASSWORD = "a long password";
	/** Hashed once, outside the watched encoder (calling a spy while stubbing breaks Mockito). */
	private static final String PASSWORD_HASH = PasswordEncoderFactories.createDelegatingPasswordEncoder().encode(PASSWORD);

	@Autowired
	private MockMvc mockMvc;

	/** The real encoder, watched: every failed login must run a password check (same timing). */
	@MockitoSpyBean
	private PasswordEncoder passwordEncoder;

	@MockitoBean
	private UserRepository userRepository;

	@MockitoBean
	private UserMapper userMapper;

	@MockitoBean
	private RoleRequestService roleRequestService;

	@Test
	void loginAndSignupPagesAreOpenAndTheirFormsCarryTheCsrfToken() throws Exception {
		mockMvc.perform(get("/login"))
				.andExpect(status().isOk())
				.andExpect(content().string(Matchers.containsString("name=\"_csrf\"")));
		mockMvc.perform(get("/signup"))
				.andExpect(status().isOk())
				.andExpect(content().string(Matchers.containsString("name=\"_csrf\"")));
	}

	@Test
	void stylesheetAndIconAreOpen() throws Exception {
		mockMvc.perform(get("/css/gatekeeper.css")).andExpect(status().isOk());
		mockMvc.perform(get("/favicon.svg")).andExpect(status().isOk());
	}

	@Test
	void otherPagesNeedLoginAndGoToTheLoginPage() throws Exception {
		mockMvc.perform(get("/"))
				.andExpect(status().isFound())
				.andExpect(redirectedUrl("/login"));
	}

	@Test
	void aUserWhoMustChangeTheirPasswordIsSentToTheChangePage() throws Exception {
		when(userRepository.existsByIdAndPasswordChangeRequiredTrue(USER_ID)).thenReturn(true);

		mockMvc.perform(get("/").with(loggedIn())).andExpect(redirectedUrl("/change-password"));
		String page = mockMvc.perform(get("/change-password").with(loggedIn()))
				.andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString();
		assertThat(page).contains("Change your password").contains("name=\"_csrf\"");
	}

	@Test
	void theChangePageNeedsALoginAndTheCsrfToken() throws Exception {
		mockMvc.perform(get("/change-password")).andExpect(redirectedUrl("/login"));
		mockMvc.perform(post("/change-password").with(loggedIn())
				.param("currentPassword", PASSWORD).param("newPassword", "my own new password")
				.param("confirmation", "my own new password"))
				.andExpect(status().isForbidden());
		verify(userRepository, never()).saveAndFlush(any());
	}

	@Test
	void changingTheTemporaryPasswordLetsTheUserContinue() throws Exception {
		User user = account(true);
		user.setPasswordChangeRequired(true);
		when(userRepository.existsByIdAndPasswordChangeRequiredTrue(USER_ID)).thenReturn(true);
		when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));

		String page = mockMvc.perform(post("/change-password").with(csrf()).with(loggedIn())
				.param("currentPassword", PASSWORD).param("newPassword", "my own new password")
				.param("confirmation", "something else entirely"))
				.andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString();
		// Errors are shown; passwords are never sent back to the page.
		assertThat(page).contains("The passwords don&#39;t match.").doesNotContain(PASSWORD)
				.doesNotContain("my own new password");

		mockMvc.perform(post("/change-password").with(csrf()).with(loggedIn())
				.param("currentPassword", PASSWORD).param("newPassword", "my own new password")
				.param("confirmation", "my own new password"))
				.andExpect(redirectedUrl("/"));
		assertThat(user.isPasswordChangeRequired()).isFalse();
		assertThat(passwordEncoder.matches("my own new password", user.getPasswordHash())).isTrue();
		verify(userRepository).saveAndFlush(user);
	}

	@Test
	void theRoleRequestPageNeedsALoginAndTheCsrfToken() throws Exception {
		mockMvc.perform(get("/request-role").param("application", "tetrapod").param("role", "ORGANIZER"))
				.andExpect(redirectedUrl("/login"));
		mockMvc.perform(post("/request-role").with(loggedIn())
				.param("application", "tetrapod").param("role", "ORGANIZER"))
				.andExpect(status().isForbidden());
		verifyNoInteractions(roleRequestService);
	}

	@Test
	void theRoleRequestPageShowsTheFormWithItsValuesEscaped() throws Exception {
		when(roleRequestService.open(USER_ID, "tetrapod", "ORGANIZER"))
				.thenReturn(Optional.of(new RoleOffer("Tetrapod <b>", State.AVAILABLE)));

		String page = mockMvc.perform(post("/request-role").with(csrf()).with(loggedIn())
				.param("application", "tetrapod").param("role", "ORGANIZER").param("reason", "<i>" + "a".repeat(300)))
				.andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString();

		assertThat(page).contains("Tetrapod &lt;b&gt;").contains("&lt;i&gt;aaa").contains("Write 300 characters or less.")
				.contains("name=\"_csrf\"").contains("name=\"role\" value=\"ORGANIZER\"").doesNotContain("<i>");
		verify(roleRequestService, never()).ask(any(), any(), any(), any());
	}

	@Test
	void theRoleRequestPageShowsEachStateWithoutTheForm() throws Exception {
		when(roleRequestService.open(USER_ID, "tetrapod", "ORGANIZER"))
				.thenReturn(Optional.of(new RoleOffer("Tetrapod", State.REQUESTED)))
				.thenReturn(Optional.of(new RoleOffer("Tetrapod", State.GRANTED)))
				.thenReturn(Optional.empty());

		for (String text : List.of("You already asked for this role.", "You have this role.", "This role can&#39;t be requested.")) {
			String page = mockMvc.perform(get("/request-role").with(loggedIn())
					.param("application", "tetrapod").param("role", "ORGANIZER"))
					.andReturn().getResponse().getContentAsString();
			assertThat(page.replace("can't", "can&#39;t")).contains(text).doesNotContain("Send request");
		}
	}

	@Test
	void loggedInUserSeesTheHomePage() throws Exception {
		mockMvc.perform(get("/").with(loggedIn()))
				.andExpect(status().isOk())
				.andExpect(content().string(Matchers.containsString("You are logged in")));
	}

	@Test
	void signupWithoutCsrfTokenIsRefused() throws Exception {
		mockMvc.perform(post("/signup")
				.param("email", "ana@example.com")
				.param("name", "Ana")
				.param("password", PASSWORD))
				.andExpect(status().isForbidden());

		verify(userRepository, never()).save(any());
	}

	@Test
	void validSignupGoesToTheLoginPageWithAMessage() throws Exception {
		mockMvc.perform(post("/signup").with(csrf())
				.param("email", "ana@example.com")
				.param("name", "Ana")
				.param("password", PASSWORD))
				.andExpect(redirectedUrl("/login?signup"));

		verify(userRepository).save(any());
		mockMvc.perform(get("/login").param("signup", ""))
				.andExpect(content().string(Matchers.containsString("Account created")));
	}

	@Test
	void invalidSignupShowsTheErrorsKeepsTheValuesButNeverThePassword() throws Exception {
		String page = mockMvc.perform(post("/signup").with(csrf())
				.param("email", "ana@example.com")
				.param("name", "<b>Ana</b>")
				.param("password", "too short"))
				.andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString();

		assertThat(page).contains("The password must have between 12 and 128 characters.")
				.contains("value=\"ana@example.com\"")
				// Values typed are escaped, never run as HTML.
				.contains("value=\"&lt;b&gt;Ana&lt;/b&gt;\"")
				.doesNotContain("too short");
		verify(userRepository, never()).save(any());
	}

	@Test
	void loginWithTheRightPasswordAuthenticatesTheUserById() throws Exception {
		when(userRepository.findByEmail("ana@example.com")).thenReturn(Optional.of(account(true)));

		mockMvc.perform(formLogin("/login").userParameter("email").user("Ana@Example.com").password(PASSWORD))
				.andExpect(redirectedUrl("/"))
				.andExpect(authenticated().withUsername(USER_ID.toString()));
	}

	@Test
	void wrongPasswordUnknownEmailAndInactiveUserGetTheSameError() throws Exception {
		when(userRepository.findByEmail("ana@example.com")).thenReturn(Optional.of(account(true)));
		when(userRepository.findByEmail("old@example.com")).thenReturn(Optional.of(account(false)));
		when(userRepository.findByEmail("nobody@example.com")).thenReturn(Optional.empty());

		mockMvc.perform(formLogin("/login").userParameter("email").user("ana@example.com").password("wrong password!"))
				.andExpect(redirectedUrl("/login?error"))
				.andExpect(unauthenticated());
		mockMvc.perform(formLogin("/login").userParameter("email").user("old@example.com").password(PASSWORD))
				.andExpect(redirectedUrl("/login?error"))
				.andExpect(unauthenticated());
		mockMvc.perform(formLogin("/login").userParameter("email").user("nobody@example.com").password(PASSWORD))
				.andExpect(redirectedUrl("/login?error"))
				.andExpect(unauthenticated());

		mockMvc.perform(get("/login").param("error", ""))
				.andExpect(content().string(Matchers.containsString("Invalid email or password.")));
	}

	@Test
	void everyFailedLoginChecksAPasswordSoTheyAllTakeTheSameTime() throws Exception {
		when(userRepository.findByEmail("ana@example.com")).thenReturn(Optional.of(account(true)));
		when(userRepository.findByEmail("old@example.com")).thenReturn(Optional.of(account(false)));
		when(userRepository.findByEmail("nobody@example.com")).thenReturn(Optional.empty());

		for (String email : new String[] { "ana@example.com", "old@example.com", "nobody@example.com" }) {
			String password = email.startsWith("ana") ? "wrong password!" : PASSWORD;
			clearInvocations(passwordEncoder);
			mockMvc.perform(formLogin("/login").userParameter("email").user(email).password(password))
					.andExpect(redirectedUrl("/login?error"));
			verify(passwordEncoder).matches(eq(password), anyString());
		}
	}

	@Test
	void logoutGoesToTheLoginPageWithAMessage() throws Exception {
		mockMvc.perform(post("/logout").with(csrf()).with(loggedIn()))
				.andExpect(redirectedUrl("/login?logout"))
				.andExpect(unauthenticated());

		mockMvc.perform(get("/login").param("logout", ""))
				.andExpect(content().string(Matchers.containsString("You have been logged out.")));
	}

	@Test
	void apiWithoutTokenIs401ProblemDetails() throws Exception {
		mockMvc.perform(get("/api/v1/users"))
				.andExpect(status().isUnauthorized())
				.andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, Matchers.startsWith("Bearer")))
				.andExpect(jsonPath("$.code").value("auth.unauthenticated"))
				// API clients get an error, never the login page.
				.andExpect(header().doesNotExist(HttpHeaders.LOCATION));
	}

	@Test
	void apiWithAnInvalidTokenIs401() throws Exception {
		mockMvc.perform(get("/api/v1/users").header(HttpHeaders.AUTHORIZATION, "Bearer not-a-token"))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("auth.unauthenticated"));
	}

	@Test
	void apiIgnoresTheLoginSession() throws Exception {
		when(userRepository.findByEmail("ana@example.com")).thenReturn(Optional.of(account(true)));
		MockHttpSession session = (MockHttpSession) mockMvc
				.perform(formLogin("/login").userParameter("email").user("ana@example.com").password(PASSWORD))
				.andExpect(authenticated())
				.andReturn().getRequest().getSession(false);

		mockMvc.perform(get("/api/v1/me").session(session))
				.andExpect(status().isUnauthorized());
	}

	@Test
	void adminEndpointsWithoutAdminRoleAre403ProblemDetails() throws Exception {
		mockMvc.perform(get("/api/v1/users").with(jwt().authorities(new SimpleGrantedAuthority("ROLE_USER"))))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("auth.forbidden"));
	}

	@Test
	void adminEndpointsWithAdminRolePassAndNeedNoCsrfToken() throws Exception {
		mockMvc.perform(get("/api/v1/users").with(admin()))
				.andExpect(status().isNotFound());
		mockMvc.perform(post("/api/v1/users").with(admin()))
				.andExpect(status().isNotFound());
	}

	@Test
	void meEndpointsNeedAnyValidToken() throws Exception {
		mockMvc.perform(get("/api/v1/me").with(jwt()))
				.andExpect(status().isNotFound());
		mockMvc.perform(get("/api/v1/me/password").with(jwt()))
				.andExpect(status().isNotFound());
		mockMvc.perform(get("/api/v1/me"))
				.andExpect(status().isUnauthorized());
	}

	@Test
	void rolesClaimBecomesRoleAuthorities() {
		Jwt token = Jwt.withTokenValue("token").header("alg", "RS256").subject(USER_ID.toString())
				.claim("roles", new ArrayList<>(List.of("ADMIN", "USER"))).build();

		assertThat(SecurityConfig.rolesConverter().convert(token).getAuthorities())
				.extracting(GrantedAuthority::getAuthority)
				.contains("ROLE_ADMIN", "ROLE_USER");
		assertThat(SecurityConfig.rolesConverter().convert(token).getName()).isEqualTo(USER_ID.toString());
	}

	private static RequestPostProcessor admin() {
		return jwt().authorities(new SimpleGrantedAuthority("ROLE_ADMIN"));
	}

	private static RequestPostProcessor loggedIn() {
		return user(USER_ID.toString());
	}

	private User account(boolean active) {
		User user = new User();
		user.setId(USER_ID);
		user.setEmail("ana@example.com");
		user.setName("Ana");
		user.setPasswordHash(PASSWORD_HASH);
		user.setActive(active);
		return user;
	}
}
