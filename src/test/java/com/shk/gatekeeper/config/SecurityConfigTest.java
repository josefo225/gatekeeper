package com.shk.gatekeeper.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.unauthenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Optional;
import java.util.UUID;

import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import com.shk.gatekeeper.controller.HomeController;
import com.shk.gatekeeper.controller.LoginController;
import com.shk.gatekeeper.controller.SignupController;
import com.shk.gatekeeper.entity.User;
import com.shk.gatekeeper.repository.UserRepository;
import com.shk.gatekeeper.service.UserService;

/**
 * Which pages are open, CSRF, and the login form, with the real pages rendered. The real
 * {@link UserService} is the user lookup (as in the app); only its repository is mocked, so
 * there is no database.
 */
@WebMvcTest(controllers = { LoginController.class, SignupController.class, HomeController.class })
@Import({ SecurityConfig.class, UserService.class })
class SecurityConfigTest {

	private static final UUID USER_ID = UUID.randomUUID();
	private static final String PASSWORD = "a long password";

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private PasswordEncoder passwordEncoder;

	@MockitoBean
	private UserRepository userRepository;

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
	void stylesheetIsOpen() throws Exception {
		mockMvc.perform(get("/css/gatekeeper.css")).andExpect(status().isOk());
	}

	@Test
	void otherPagesNeedLoginAndGoToTheLoginPage() throws Exception {
		mockMvc.perform(get("/"))
				.andExpect(status().isFound())
				.andExpect(redirectedUrl("/login"));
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
	void logoutGoesToTheLoginPageWithAMessage() throws Exception {
		mockMvc.perform(post("/logout").with(csrf()).with(loggedIn()))
				.andExpect(redirectedUrl("/login?logout"))
				.andExpect(unauthenticated());

		mockMvc.perform(get("/login").param("logout", ""))
				.andExpect(content().string(Matchers.containsString("You have been logged out.")));
	}

	private static RequestPostProcessor loggedIn() {
		return user(USER_ID.toString());
	}

	private User account(boolean active) {
		User user = new User();
		user.setId(USER_ID);
		user.setEmail("ana@example.com");
		user.setName("Ana");
		user.setPasswordHash(passwordEncoder.encode(PASSWORD));
		user.setActive(active);
		return user;
	}
}
