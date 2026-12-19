package com.shk.gatekeeper.controller.api;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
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
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.shk.gatekeeper.dto.request.PasswordResetRequest;
import com.shk.gatekeeper.dto.request.UserAccessCreateRequest;
import com.shk.gatekeeper.dto.request.UserAccessUpdateRequest;
import com.shk.gatekeeper.dto.request.UserActiveRequest;
import com.shk.gatekeeper.dto.request.UserCreateRequest;
import com.shk.gatekeeper.dto.request.UserUpdateRequest;
import com.shk.gatekeeper.dto.response.ApplicationSummaryResponse;
import com.shk.gatekeeper.dto.response.UserAccessResponse;
import com.shk.gatekeeper.dto.response.UserResponse;
import com.shk.gatekeeper.entity.User;
import com.shk.gatekeeper.exception.BusinessRuleException;
import com.shk.gatekeeper.exception.GlobalExceptionHandler;
import com.shk.gatekeeper.exception.ResourceNotFoundException;
import com.shk.gatekeeper.service.AccessService;
import com.shk.gatekeeper.service.UserService;

@ExtendWith(MockitoExtension.class)
class UserControllerTest {

	private static final UUID ID = UUID.fromString("3f1c2a9e-7b4d-4c1e-9a2f-5d6e8b0c1a23");
	private static final Instant NOW = Instant.parse("2026-12-15T10:00:00Z");

	@Mock
	private UserService userService;

	@Mock
	private AccessService accessService;

	private MockMvc mockMvc;

	@BeforeEach
	void setUp() {
		mockMvc = MockMvcBuilders.standaloneSetup(new UserController(userService, accessService))
				.setControllerAdvice(new GlobalExceptionHandler())
				.setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver())
				.build();
	}

	@Test
	void listReturnsAPageSortedByNameByDefault() throws Exception {
		when(userService.search(isNull(), isNull(), isNull(), eq(false), any()))
				.thenReturn(new PageImpl<>(List.of(user()), PageRequest.of(0, 20), 1));

		mockMvc.perform(get("/api/v1/users").param("hasAccess", "false"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.content[0].id").value(ID.toString()))
				.andExpect(jsonPath("$.content[0].email").value("ana@example.com"))
				.andExpect(jsonPath("$.content[0].access[0].application.code").value("mybudget"))
				.andExpect(jsonPath("$.content[0].access[0].roles[0]").value("USER"))
				.andExpect(jsonPath("$.content[0].passwordHash").doesNotExist())
				.andExpect(jsonPath("$.page.totalElements").value(1))
				.andExpect(jsonPath("$.page.size").value(20));

		ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
		verify(userService).search(isNull(), isNull(), isNull(), eq(false), pageable.capture());
		org.assertj.core.api.Assertions.assertThat(pageable.getValue().getSort()).isEqualTo(Sort.by("name"));
	}

	@Test
	void listPassesTheFilters() throws Exception {
		when(userService.search(eq("ana"), eq("example"), eq(true), isNull(), any())).thenReturn(new PageImpl<>(List.of()));

		mockMvc.perform(get("/api/v1/users").param("name", "ana").param("email", "example").param("active", "true"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.content").isEmpty());
	}

	@Test
	void getReturnsTheUser() throws Exception {
		when(userService.get(ID)).thenReturn(user());

		mockMvc.perform(get("/api/v1/users/{id}", ID))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.name").value("Ana"))
				.andExpect(jsonPath("$.version").value(2))
				.andExpect(jsonPath("$.createdAt").value("2026-12-15T10:00:00Z"));
	}

	@Test
	void getAnUnknownUserIs404WithCode() throws Exception {
		when(userService.get(ID)).thenThrow(new ResourceNotFoundException("User", ID));

		mockMvc.perform(get("/api/v1/users/{id}", ID))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("user.notFound"))
				.andExpect(jsonPath("$.args.id").value(ID.toString()));
	}

	@Test
	void getWithAnInvalidIdIs400() throws Exception {
		mockMvc.perform(get("/api/v1/users/not-a-uuid"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("request.invalid"));
	}

	@Test
	void createIs201WithTheUserWithoutThePassword() throws Exception {
		when(userService.create(new UserCreateRequest("ana@example.com", "Ana", "temporary password"))).thenReturn(user());

		mockMvc.perform(post("/api/v1/users").contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\": \"ana@example.com\", \"name\": \"Ana\", \"temporaryPassword\": \"temporary password\"}"))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.id").value(ID.toString()))
				.andExpect(jsonPath("$.temporaryPassword").doesNotExist())
				.andExpect(jsonPath("$.passwordHash").doesNotExist());
	}

	@Test
	void createWithInvalidFieldsIs400WithErrors() throws Exception {
		mockMvc.perform(post("/api/v1/users").contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\": \"not an email\", \"name\": \" \", \"temporaryPassword\": \"short\"}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("request.validation"))
				.andExpect(jsonPath("$.errors.email.code").value("Email"))
				.andExpect(jsonPath("$.errors.name.code").value("NotBlank"))
				.andExpect(jsonPath("$.errors.temporaryPassword.code").value("Size"));
		verify(userService, never()).create(any());
	}

	@Test
	void createWithATakenEmailIs422() throws Exception {
		when(userService.create(any())).thenThrow(new BusinessRuleException("user.emailTaken",
				"A user with email ana@example.com already exists", Map.of("email", "ana@example.com")));

		mockMvc.perform(post("/api/v1/users").contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\": \"ana@example.com\", \"name\": \"Ana\", \"temporaryPassword\": \"temporary password\"}"))
				.andExpect(status().isUnprocessableContent())
				.andExpect(jsonPath("$.code").value("user.emailTaken"))
				.andExpect(jsonPath("$.args.email").value("ana@example.com"));
	}

	@Test
	void updateReturnsTheUser() throws Exception {
		when(userService.update(ID, new UserUpdateRequest("ana@example.com", "Ana", 2L))).thenReturn(user());

		mockMvc.perform(put("/api/v1/users/{id}", ID).contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\": \"ana@example.com\", \"name\": \"Ana\", \"version\": 2}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.name").value("Ana"));
	}

	@Test
	void updateWithoutVersionIs400WithErrors() throws Exception {
		mockMvc.perform(put("/api/v1/users/{id}", ID).contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\": \"ana@example.com\", \"name\": \"Ana\"}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors.version.code").value("NotNull"));
		verify(userService, never()).update(any(), any());
	}

	@Test
	void updateWithAStaleVersionIs409() throws Exception {
		when(userService.update(any(), any())).thenThrow(new ObjectOptimisticLockingFailureException(User.class, ID));

		mockMvc.perform(put("/api/v1/users/{id}", ID).contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\": \"ana@example.com\", \"name\": \"Ana\", \"version\": 1}"))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("conflict.version"));
	}

	@Test
	void setActiveReturnsTheUser() throws Exception {
		when(userService.setActive(ID, new UserActiveRequest(false, 2L))).thenReturn(user());

		mockMvc.perform(patch("/api/v1/users/{id}/active", ID).contentType(MediaType.APPLICATION_JSON)
				.content("{\"active\": false, \"version\": 2}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.id").value(ID.toString()));
	}

	@Test
	void setActiveWithoutVersionIs400WithErrors() throws Exception {
		mockMvc.perform(patch("/api/v1/users/{id}/active", ID).contentType(MediaType.APPLICATION_JSON)
				.content("{\"active\": false}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("request.validation"))
				.andExpect(jsonPath("$.errors.version.code").value("NotNull"));
		verify(userService, never()).setActive(any(), any());
	}

	@Test
	void selfDeactivationIs422() throws Exception {
		when(userService.setActive(ID, new UserActiveRequest(false, 2L))).thenThrow(
				new BusinessRuleException("user.selfDeactivation", "You can't deactivate your own account.", Map.of()));

		mockMvc.perform(patch("/api/v1/users/{id}/active", ID).contentType(MediaType.APPLICATION_JSON)
				.content("{\"active\": false, \"version\": 2}"))
				.andExpect(status().isUnprocessableContent())
				.andExpect(jsonPath("$.code").value("user.selfDeactivation"));
	}

	@Test
	void grantIs201WithTheGrant() throws Exception {
		when(accessService.grant(ID, new UserAccessCreateRequest("mybudget", List.of("USER")))).thenReturn(access());

		mockMvc.perform(post("/api/v1/users/{id}/access", ID).contentType(MediaType.APPLICATION_JSON)
				.content("{\"applicationCode\": \"mybudget\", \"roles\": [\"USER\"]}"))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.application.name").value("My Budget"))
				.andExpect(jsonPath("$.roles[0]").value("USER"));
	}

	@Test
	void grantWithoutRolesOrWithABlankRoleIs400() throws Exception {
		mockMvc.perform(post("/api/v1/users/{id}/access", ID).contentType(MediaType.APPLICATION_JSON)
				.content("{\"applicationCode\": \"mybudget\", \"roles\": []}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors.roles.code").value("NotEmpty"));
		mockMvc.perform(post("/api/v1/users/{id}/access", ID).contentType(MediaType.APPLICATION_JSON)
				.content("{\"applicationCode\": \"\", \"roles\": [\" \"]}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors.applicationCode.code").value("NotBlank"))
				.andExpect(jsonPath("$.errors['roles[0]'].code").value("NotBlank"));
		verify(accessService, never()).grant(any(), any());
	}

	@Test
	void changeRolesReturnsTheGrant() throws Exception {
		when(accessService.changeRoles(ID, "mybudget", new UserAccessUpdateRequest(List.of("USER"), 0L)))
				.thenReturn(access());

		mockMvc.perform(put("/api/v1/users/{id}/access/{code}", ID, "mybudget").contentType(MediaType.APPLICATION_JSON)
				.content("{\"roles\": [\"USER\"], \"version\": 0}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.version").value(0));
	}

	@Test
	void resetPasswordReturnsTheUserWithoutThePassword() throws Exception {
		when(userService.resetPassword(ID, new PasswordResetRequest("temporary password", 2L))).thenReturn(user());

		mockMvc.perform(put("/api/v1/users/{id}/password", ID).contentType(MediaType.APPLICATION_JSON)
				.content("{\"temporaryPassword\": \"temporary password\", \"version\": 2}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.id").value(ID.toString()))
				.andExpect(jsonPath("$.passwordChangeRequired").exists())
				.andExpect(jsonPath("$.temporaryPassword").doesNotExist());
	}

	@Test
	void resetPasswordWithAShortPasswordIs400() throws Exception {
		mockMvc.perform(put("/api/v1/users/{id}/password", ID).contentType(MediaType.APPLICATION_JSON)
				.content("{\"temporaryPassword\": \"short\", \"version\": 2}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors.temporaryPassword.code").value("Size"))
				.andExpect(jsonPath("$.errors.temporaryPassword.args.min").value(12));
		verify(userService, never()).resetPassword(any(), any());
	}

	@Test
	void revokeIs204() throws Exception {
		mockMvc.perform(delete("/api/v1/users/{id}/access/{code}", ID, "mybudget"))
				.andExpect(status().isNoContent());

		verify(accessService).revoke(ID, "mybudget");
	}

	private static UserResponse user() {
		return new UserResponse(ID, "ana@example.com", "Ana", true, false, 2, NOW, NOW, "system", List.of(access()));
	}

	private static UserAccessResponse access() {
		return new UserAccessResponse(new ApplicationSummaryResponse("mybudget", "My Budget"), List.of("USER"), 0,
				NOW, NOW, "system");
	}
}
