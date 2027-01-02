package com.shk.gatekeeper.controller.page;

import static org.mockito.ArgumentMatchers.any;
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
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.servlet.view.InternalResourceViewResolver;

import com.shk.gatekeeper.service.RoleRequestService;
import com.shk.gatekeeper.service.RoleRequestService.RoleOffer;
import com.shk.gatekeeper.service.RoleRequestService.State;

@ExtendWith(MockitoExtension.class)
class RoleRequestPageControllerTest {

	private static final UUID USER_ID = UUID.randomUUID();
	private static final Principal PRINCIPAL = USER_ID::toString;
	private static final RoleOffer AVAILABLE = new RoleOffer("Tetrapod", State.AVAILABLE);
	private static final RoleOffer REQUESTED = new RoleOffer("Tetrapod", State.REQUESTED);

	@Mock
	private RoleRequestService roleRequestService;

	private MockMvc mockMvc;

	@BeforeEach
	void setUp() {
		mockMvc = MockMvcBuilders.standaloneSetup(new RoleRequestPageController(roleRequestService))
				// Views aren't rendered here (SecurityConfigTest renders the real pages).
				.setViewResolvers(new InternalResourceViewResolver("/templates/", ".html"))
				.build();
	}

	@Test
	void opensThePageForTheLoggedInUser() throws Exception {
		when(roleRequestService.open(USER_ID, "tetrapod", "ORGANIZER")).thenReturn(Optional.of(AVAILABLE));

		mockMvc.perform(link(get("/request-role")))
				.andExpect(status().isOk())
				.andExpect(view().name("request-role"))
				.andExpect(model().attribute("offer", AVAILABLE));
	}

	@Test
	void sendsTheRequestForTheSessionsUserWhateverTheFormSays() throws Exception {
		when(roleRequestService.ask(USER_ID, "tetrapod", "ORGANIZER", "I run\na shop")).thenReturn(Optional.of(REQUESTED));

		mockMvc.perform(link(post("/request-role")).param("reason", " I run\r\na shop ")
				.param("userId", UUID.randomUUID().toString()))
				.andExpect(status().isOk())
				.andExpect(model().attribute("offer", REQUESTED));
	}

	@Test
	void aReasonThatIsTooLongShowsTheFormAgainAndSendsNothing() throws Exception {
		when(roleRequestService.open(USER_ID, "tetrapod", "ORGANIZER")).thenReturn(Optional.of(AVAILABLE));

		mockMvc.perform(link(post("/request-role")).param("reason", "a".repeat(301)))
				.andExpect(view().name("request-role"))
				.andExpect(model().attributeHasFieldErrorCode("roleRequestForm", "reason", "Size"));
		verify(roleRequestService, never()).ask(any(), any(), any(), any());
	}

	@Test
	void aRoleThatCantBeRequestedIs404() throws Exception {
		when(roleRequestService.open(any(), any(), any())).thenReturn(Optional.empty());

		mockMvc.perform(link(get("/request-role"))).andExpect(status().isNotFound()).andExpect(view().name("request-role"));
		mockMvc.perform(get("/request-role").principal(PRINCIPAL)).andExpect(status().isNotFound());
	}

	@Test
	void aUserWhoseAccessWasRemovedGoesToTheWaitingPage() throws Exception {
		when(roleRequestService.open(USER_ID, "tetrapod", "ORGANIZER"))
				.thenReturn(Optional.of(new RoleOffer("Tetrapod", State.BLOCKED)));

		mockMvc.perform(link(get("/request-role"))).andExpect(redirectedUrl("/access-pending"));
	}

	private static MockHttpServletRequestBuilder link(MockHttpServletRequestBuilder request) {
		return request.principal(PRINCIPAL).param("application", "tetrapod").param("role", "ORGANIZER");
	}
}
