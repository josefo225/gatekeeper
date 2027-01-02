package com.shk.gatekeeper.controller.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.shk.gatekeeper.dto.request.RoleRequestApprovedRequest;
import com.shk.gatekeeper.dto.response.ApplicationSummaryResponse;
import com.shk.gatekeeper.dto.response.RoleRequestResponse;
import com.shk.gatekeeper.dto.response.UserSummaryResponse;
import com.shk.gatekeeper.entity.RoleRequestStatus;
import com.shk.gatekeeper.exception.BusinessRuleException;
import com.shk.gatekeeper.exception.GlobalExceptionHandler;
import com.shk.gatekeeper.service.RoleRequestService;

@ExtendWith(MockitoExtension.class)
class RoleRequestControllerTest {

	private static final Instant NOW = Instant.parse("2027-01-01T10:00:00Z");
	private static final UUID USER_ID = UUID.randomUUID();

	@Mock
	private RoleRequestService roleRequestService;

	private MockMvc mockMvc;

	@BeforeEach
	void setUp() {
		mockMvc = MockMvcBuilders.standaloneSetup(new RoleRequestController(roleRequestService))
				.setControllerAdvice(new GlobalExceptionHandler())
				.setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver())
				.build();
	}

	@Test
	void listReturnsTheOnesWaitingFirstByDefault() throws Exception {
		when(roleRequestService.search(isNull(), isNull(), any()))
				.thenReturn(new PageImpl<>(List.of(request()), PageRequest.of(0, 20), 1));

		mockMvc.perform(get("/api/v1/role-requests"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.content[0].id").value(5))
				.andExpect(jsonPath("$.content[0].user.id").value(USER_ID.toString()))
				.andExpect(jsonPath("$.content[0].user.email").value("ana@example.com"))
				.andExpect(jsonPath("$.content[0].application.code").value("tetrapod"))
				.andExpect(jsonPath("$.content[0].role").value("ORGANIZER"))
				.andExpect(jsonPath("$.content[0].reason").value("I run a shop"))
				.andExpect(jsonPath("$.content[0].status").value("PENDING"))
				.andExpect(jsonPath("$.page.totalElements").value(1));

		ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
		verify(roleRequestService).search(isNull(), isNull(), pageable.capture());
		assertThat(pageable.getValue().getSort()).isEqualTo(Sort.by("status", "createdAt"));
	}

	@Test
	void listPassesTheFiltersAndRefusesAnUnknownStatus() throws Exception {
		when(roleRequestService.search(eq(RoleRequestStatus.REJECTED), eq("tetrapod"), any())).thenReturn(new PageImpl<>(List.of()));

		mockMvc.perform(get("/api/v1/role-requests").param("status", "REJECTED").param("application", "tetrapod"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.content").isEmpty());
		mockMvc.perform(get("/api/v1/role-requests").param("status", "WAITING"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("request.invalid"));
	}

	@Test
	void setApprovedReturnsTheRequest() throws Exception {
		when(roleRequestService.setApproved(5L, new RoleRequestApprovedRequest(true, 2L))).thenReturn(request());

		mockMvc.perform(patch("/api/v1/role-requests/5/approved").contentType(MediaType.APPLICATION_JSON)
				.content("{\"approved\": true, \"version\": 2}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.version").value(2));
	}

	@Test
	void setApprovedWithoutItsFieldsIs400() throws Exception {
		mockMvc.perform(patch("/api/v1/role-requests/5/approved").contentType(MediaType.APPLICATION_JSON).content("{}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors.approved.code").value("NotNull"))
				.andExpect(jsonPath("$.errors.version.code").value("NotNull"));
		verify(roleRequestService, never()).setApproved(any(), any());
	}

	@Test
	void anApprovedRequestIs422() throws Exception {
		when(roleRequestService.setApproved(any(), any()))
				.thenThrow(new BusinessRuleException("roleRequest.approved", "The request is already approved", Map.of()));

		mockMvc.perform(patch("/api/v1/role-requests/5/approved").contentType(MediaType.APPLICATION_JSON)
				.content("{\"approved\": false, \"version\": 2}"))
				.andExpect(status().isUnprocessableContent())
				.andExpect(jsonPath("$.code").value("roleRequest.approved"));
	}

	private static RoleRequestResponse request() {
		return new RoleRequestResponse(5L, new UserSummaryResponse(USER_ID, "ana@example.com", "Ana"),
				new ApplicationSummaryResponse("tetrapod", "Tetrapod"), "ORGANIZER", "I run a shop",
				RoleRequestStatus.PENDING, 2, NOW, NOW, "system");
	}
}
