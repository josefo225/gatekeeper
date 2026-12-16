package com.shk.gatekeeper.controller.page;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.servlet.view.InternalResourceViewResolver;

import com.shk.gatekeeper.dto.request.SignupRequest;
import com.shk.gatekeeper.service.UserService;

@ExtendWith(MockitoExtension.class)
class SignupControllerTest {

	@Mock
	private UserService userService;

	private MockMvc mockMvc;

	@BeforeEach
	void setUp() {
		mockMvc = MockMvcBuilders.standaloneSetup(new SignupController(userService))
				// Views aren't rendered here (SecurityConfigTest renders the real pages).
				.setViewResolvers(new InternalResourceViewResolver("/templates/", ".html"))
				.build();
	}

	@Test
	void showsAnEmptyForm() throws Exception {
		mockMvc.perform(get("/signup"))
				.andExpect(status().isOk())
				.andExpect(view().name("signup"))
				.andExpect(model().attribute("signupRequest", SignupRequest.empty()));
	}

	@Test
	void validSignupCreatesTheAccountAndGoesToTheLoginPage() throws Exception {
		mockMvc.perform(post("/signup")
				.param("email", "ana@example.com")
				.param("name", "Ana")
				.param("password", "a long password"))
				.andExpect(status().isFound())
				.andExpect(redirectedUrl("/login?signup"));

		verify(userService).signup(new SignupRequest("ana@example.com", "Ana", "a long password"));
	}

	@Test
	void invalidSignupShowsTheFormAgainWithTheErrorsAndTheValuesTyped() throws Exception {
		MvcResult result = mockMvc.perform(post("/signup")
				.param("email", "not-an-email")
				.param("name", "")
				.param("password", "short"))
				.andExpect(status().isOk())
				.andExpect(view().name("signup"))
				.andExpect(model().attributeHasFieldErrorCode("signupRequest", "email", "Email"))
				.andExpect(model().attributeHasFieldErrorCode("signupRequest", "name", "NotBlank"))
				.andExpect(model().attributeHasFieldErrorCode("signupRequest", "password", "Size"))
				.andReturn();

		SignupRequest form = (SignupRequest) result.getModelAndView().getModel().get("signupRequest");
		assertThat(form.email()).isEqualTo("not-an-email");
		verify(userService, never()).signup(any());
	}

	@Test
	void missingPasswordIsAnError() throws Exception {
		mockMvc.perform(post("/signup")
				.param("email", "ana@example.com")
				.param("name", "Ana"))
				.andExpect(view().name("signup"))
				.andExpect(model().attributeHasFieldErrorCode("signupRequest", "password", "NotNull"));

		verify(userService, never()).signup(any());
	}
}
