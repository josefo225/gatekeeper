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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.Map;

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

import com.shk.gatekeeper.dto.request.ApplicationActiveRequest;
import com.shk.gatekeeper.dto.request.ApplicationCreateRequest;
import com.shk.gatekeeper.dto.request.ApplicationRolesRequest;
import com.shk.gatekeeper.dto.request.ApplicationUpdateRequest;
import com.shk.gatekeeper.dto.response.ApplicationResponse;
import com.shk.gatekeeper.exception.BusinessRuleException;
import com.shk.gatekeeper.exception.GlobalExceptionHandler;
import com.shk.gatekeeper.exception.ResourceNotFoundException;
import com.shk.gatekeeper.service.ApplicationService;

@ExtendWith(MockitoExtension.class)
class ApplicationControllerTest {

	private static final Instant NOW = Instant.parse("2026-12-15T10:00:00Z");

	@Mock
	private ApplicationService applicationService;

	private MockMvc mockMvc;

	@BeforeEach
	void setUp() {
		mockMvc = MockMvcBuilders.standaloneSetup(new ApplicationController(applicationService))
				.setControllerAdvice(new GlobalExceptionHandler())
				.setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver())
				.build();
	}

	@Test
	void listReturnsAPageSortedByCodeByDefault() throws Exception {
		when(applicationService.search(isNull(), isNull(), any()))
				.thenReturn(new PageImpl<>(List.of(application()), PageRequest.of(0, 20), 1));

		mockMvc.perform(get("/api/v1/applications"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.content[0].code").value("mybudget"))
				.andExpect(jsonPath("$.content[0].name").value("My Budget"))
				.andExpect(jsonPath("$.content[0].id").doesNotExist())
				.andExpect(jsonPath("$.page.totalElements").value(1));

		ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
		verify(applicationService).search(isNull(), isNull(), pageable.capture());
		assertThat(pageable.getValue().getSort()).isEqualTo(Sort.by("code"));
	}

	@Test
	void listPassesTheFilters() throws Exception {
		when(applicationService.search(eq("budget"), eq(false), any())).thenReturn(new PageImpl<>(List.of()));

		mockMvc.perform(get("/api/v1/applications").param("name", "budget").param("active", "false"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.content").isEmpty());
	}

	@Test
	void getReturnsTheApplicationOr404() throws Exception {
		when(applicationService.get("mybudget")).thenReturn(application());
		mockMvc.perform(get("/api/v1/applications/mybudget"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.version").value(1))
				.andExpect(jsonPath("$.createdAt").value("2026-12-15T10:00:00Z"));

		when(applicationService.get("shop")).thenThrow(new ResourceNotFoundException("Application", "shop"));
		mockMvc.perform(get("/api/v1/applications/shop"))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("application.notFound"));
	}

	@Test
	void createIs201() throws Exception {
		when(applicationService.create(new ApplicationCreateRequest("mybudget", "My Budget"))).thenReturn(application());

		mockMvc.perform(post("/api/v1/applications").contentType(MediaType.APPLICATION_JSON)
				.content("{\"code\": \"mybudget\", \"name\": \"My Budget\"}"))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.code").value("mybudget"));
	}

	@Test
	void createWithAnInvalidCodeIs400WithErrors() throws Exception {
		mockMvc.perform(post("/api/v1/applications").contentType(MediaType.APPLICATION_JSON)
				.content("{\"code\": \"My Budget\", \"name\": \"\"}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("request.validation"))
				.andExpect(jsonPath("$.errors.code.code").value("Pattern"))
				.andExpect(jsonPath("$.errors.name.code").value("NotBlank"));
		verify(applicationService, never()).create(any());
	}

	@Test
	void createWithATakenCodeIs422() throws Exception {
		when(applicationService.create(any())).thenThrow(new BusinessRuleException("application.codeTaken",
				"An application with code mybudget already exists", Map.of("code", "mybudget")));

		mockMvc.perform(post("/api/v1/applications").contentType(MediaType.APPLICATION_JSON)
				.content("{\"code\": \"mybudget\", \"name\": \"My Budget\"}"))
				.andExpect(status().isUnprocessableContent())
				.andExpect(jsonPath("$.code").value("application.codeTaken"))
				.andExpect(jsonPath("$.args.code").value("mybudget"));
	}

	@Test
	void updateReturnsTheApplication() throws Exception {
		when(applicationService.update("mybudget", new ApplicationUpdateRequest("Budget", 1L))).thenReturn(application());

		mockMvc.perform(put("/api/v1/applications/mybudget").contentType(MediaType.APPLICATION_JSON)
				.content("{\"name\": \"Budget\", \"version\": 1}"))
				.andExpect(status().isOk());
	}

	@Test
	void updateRolesReturnsTheApplicationWithItsRoles() throws Exception {
		when(applicationService.updateRoles("mybudget", new ApplicationRolesRequest("USER", false, List.of("OWNER"), 1L)))
				.thenReturn(application());

		mockMvc.perform(put("/api/v1/applications/mybudget/roles").contentType(MediaType.APPLICATION_JSON)
				.content("{\"defaultRole\": \"USER\", \"automaticAccess\": false, \"requestableRoles\": [\"OWNER\"], \"version\": 1}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.defaultRole").value("USER"))
				.andExpect(jsonPath("$.automaticAccess").value(false))
				.andExpect(jsonPath("$.requestableRoles[0]").value("OWNER"));
	}

	@Test
	void updateRolesWithoutTheSwitchTheListOrTheVersionIs400() throws Exception {
		mockMvc.perform(put("/api/v1/applications/mybudget/roles").contentType(MediaType.APPLICATION_JSON)
				.content("{\"defaultRole\": \"USER\"}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors.automaticAccess.code").value("NotNull"))
				.andExpect(jsonPath("$.errors.requestableRoles.code").value("NotNull"))
				.andExpect(jsonPath("$.errors.version.code").value("NotNull"));
		verify(applicationService, never()).updateRoles(any(), any());
	}

	@Test
	void setActiveWithoutVersionIs400() throws Exception {
		mockMvc.perform(patch("/api/v1/applications/mybudget/active").contentType(MediaType.APPLICATION_JSON)
				.content("{\"active\": false}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors.version.code").value("NotNull"));

		when(applicationService.setActive("mybudget", new ApplicationActiveRequest(false, 1L))).thenReturn(application());
		mockMvc.perform(patch("/api/v1/applications/mybudget/active").contentType(MediaType.APPLICATION_JSON)
				.content("{\"active\": false, \"version\": 1}"))
				.andExpect(status().isOk());
	}

	private static ApplicationResponse application() {
		return new ApplicationResponse("mybudget", "My Budget", true, "USER", false, List.of("OWNER"), 1, NOW, NOW, "system");
	}
}
