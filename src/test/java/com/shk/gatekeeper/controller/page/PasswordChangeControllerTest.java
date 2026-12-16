package com.shk.gatekeeper.controller.page;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

import java.security.Principal;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.security.web.savedrequest.HttpSessionRequestCache;
import org.springframework.web.servlet.view.InternalResourceViewResolver;

import com.shk.gatekeeper.dto.request.PasswordChangeRequest;
import com.shk.gatekeeper.exception.BusinessRuleException;
import com.shk.gatekeeper.service.UserService;

@ExtendWith(MockitoExtension.class)
class PasswordChangeControllerTest {

	private static final UUID USER_ID = UUID.randomUUID();
	private static final Principal PRINCIPAL = USER_ID::toString;
	private static final String NEW_PASSWORD = "my own new password";

	@Mock
	private UserService userService;

	private MockMvc mockMvc;

	@BeforeEach
	void setUp() {
		mockMvc = MockMvcBuilders.standaloneSetup(new PasswordChangeController(userService))
				// Views aren't rendered here (SecurityConfigTest renders the real pages).
				.setViewResolvers(new InternalResourceViewResolver("/templates/", ".html"))
				.build();
	}

	@Test
	void showsAnEmptyFormToAUserWhoMustChangeTheirPassword() throws Exception {
		when(userService.isPasswordChangeRequired(USER_ID)).thenReturn(true);

		mockMvc.perform(get("/change-password").principal(PRINCIPAL))
				.andExpect(status().isOk())
				.andExpect(view().name("change-password"))
				.andExpect(model().attribute("passwordChangeRequest", PasswordChangeRequest.empty()));
	}

	@Test
	void otherUsersGoHome() throws Exception {
		when(userService.isPasswordChangeRequired(USER_ID)).thenReturn(false);

		mockMvc.perform(get("/change-password").principal(PRINCIPAL)).andExpect(redirectedUrl("/"));
		mockMvc.perform(form("temporary password", NEW_PASSWORD, NEW_PASSWORD)).andExpect(redirectedUrl("/"));
		verify(userService, never()).changePassword(any(), any(), any());
	}

	@Test
	void aValidChangeGoesBackWhereTheUserWasGoingWithANewSessionId() throws Exception {
		when(userService.isPasswordChangeRequired(USER_ID)).thenReturn(true);
		MockHttpSession session = new MockHttpSession();
		MockHttpServletRequest original = new MockHttpServletRequest("GET", "/oauth2/authorize");
		original.setQueryString("client_id=postman");
		original.setSession(session);
		new HttpSessionRequestCache().saveRequest(original, new MockHttpServletResponse());
		String oldSessionId = session.getId();

		MvcResult result = mockMvc.perform(form("temporary password", NEW_PASSWORD, NEW_PASSWORD).session(session))
				.andExpect(status().isFound())
				.andReturn();

		assertThat(result.getResponse().getRedirectedUrl()).contains("/oauth2/authorize?client_id=postman");
		assertThat(result.getRequest().getSession().getId()).isNotEqualTo(oldSessionId);
		verify(userService).changePassword(USER_ID, "temporary password", NEW_PASSWORD);
	}

	@Test
	void aValidChangeWithNowhereToGoBackGoesHome() throws Exception {
		when(userService.isPasswordChangeRequired(USER_ID)).thenReturn(true);

		mockMvc.perform(form("temporary password", NEW_PASSWORD, NEW_PASSWORD).session(new MockHttpSession()))
				.andExpect(redirectedUrl("/"));
	}

	@Test
	void aConfirmationThatDoesntMatchShowsAnError() throws Exception {
		when(userService.isPasswordChangeRequired(USER_ID)).thenReturn(true);

		mockMvc.perform(form("temporary password", NEW_PASSWORD, "something else entirely"))
				.andExpect(view().name("change-password"))
				.andExpect(model().attributeHasFieldErrorCode("passwordChangeRequest", "confirmation", "password.mismatch"));
		verify(userService, never()).changePassword(any(), any(), any());
	}

	@Test
	void aShortPasswordOrAnEmptyCurrentPasswordShowsErrors() throws Exception {
		when(userService.isPasswordChangeRequired(USER_ID)).thenReturn(true);

		mockMvc.perform(form("", "short", "short"))
				.andExpect(view().name("change-password"))
				.andExpect(model().attributeHasFieldErrorCode("passwordChangeRequest", "newPassword", "Size"))
				.andExpect(model().attributeHasFieldErrorCode("passwordChangeRequest", "currentPassword", "NotEmpty"));
		verify(userService, never()).changePassword(any(), any(), any());
	}

	@Test
	void aWrongCurrentPasswordShowsItsErrorOnThatField() throws Exception {
		when(userService.isPasswordChangeRequired(USER_ID)).thenReturn(true);
		doThrow(new BusinessRuleException("password.currentIncorrect", "The current password is not correct.", Map.of()))
				.when(userService).changePassword(USER_ID, "wrong password!", NEW_PASSWORD);

		mockMvc.perform(form("wrong password!", NEW_PASSWORD, NEW_PASSWORD))
				.andExpect(view().name("change-password"))
				.andExpect(model().attributeHasFieldErrorCode("passwordChangeRequest", "currentPassword",
						"password.currentIncorrect"));
	}

	@Test
	void theSamePasswordShowsItsErrorOnTheNewPassword() throws Exception {
		when(userService.isPasswordChangeRequired(USER_ID)).thenReturn(true);
		doThrow(new BusinessRuleException("password.unchanged", "The new password must be different.", Map.of()))
				.when(userService).changePassword(USER_ID, "temporary password", "temporary password");

		mockMvc.perform(form("temporary password", "temporary password", "temporary password"))
				.andExpect(model().attributeHasFieldErrorCode("passwordChangeRequest", "newPassword", "password.unchanged"));
	}

	private static MockHttpServletRequestBuilder form(String current, String newPassword, String confirmation) {
		return post("/change-password").principal(PRINCIPAL)
				.param("currentPassword", current)
				.param("newPassword", newPassword)
				.param("confirmation", confirmation);
	}
}
