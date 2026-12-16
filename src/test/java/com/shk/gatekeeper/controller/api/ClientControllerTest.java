package com.shk.gatekeeper.controller.api;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.shk.gatekeeper.dto.request.ClientCreateRequest;
import com.shk.gatekeeper.dto.request.ClientUpdateRequest;
import com.shk.gatekeeper.dto.response.ApplicationSummaryResponse;
import com.shk.gatekeeper.dto.response.ClientResponse;
import com.shk.gatekeeper.exception.BusinessRuleException;
import com.shk.gatekeeper.exception.GlobalExceptionHandler;
import com.shk.gatekeeper.exception.ResourceNotFoundException;
import com.shk.gatekeeper.service.ClientService;

@ExtendWith(MockitoExtension.class)
class ClientControllerTest {

	private static final String WEB = "https://budget.example.com/callback";

	@Mock
	private ClientService clientService;

	private MockMvc mockMvc;

	@BeforeEach
	void setUp() {
		mockMvc = MockMvcBuilders.standaloneSetup(new ClientController(clientService))
				.setControllerAdvice(new GlobalExceptionHandler())
				.build();
	}

	@Test
	void listReturnsAPlainArray() throws Exception {
		when(clientService.list("mybudget")).thenReturn(List.of(client()));

		mockMvc.perform(get("/api/v1/applications/mybudget/clients"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[0].clientId").value("mybudget-web"))
				.andExpect(jsonPath("$[0].application.code").value("mybudget"))
				.andExpect(jsonPath("$[0].redirectUris[0]").value(WEB))
				.andExpect(jsonPath("$[0].clientSecret").doesNotExist());
	}

	@Test
	void getAnUnknownClientIs404() throws Exception {
		when(clientService.get("mybudget", "nope")).thenThrow(new ResourceNotFoundException("Client", "nope"));

		mockMvc.perform(get("/api/v1/applications/mybudget/clients/nope"))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("client.notFound"));
	}

	@Test
	void createIs201WithoutPostLogoutUris() throws Exception {
		when(clientService.create("mybudget",
				new ClientCreateRequest("mybudget-web", "Web", List.of(WEB), List.of(), List.of("openid"))))
				.thenReturn(client());

		mockMvc.perform(post("/api/v1/applications/mybudget/clients").contentType(MediaType.APPLICATION_JSON)
				.content("{\"clientId\": \"mybudget-web\", \"name\": \"Web\", \"redirectUris\": [\"" + WEB
						+ "\"], \"scopes\": [\"openid\"]}"))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.createdAt").value("2026-12-15T10:00:00Z"));
	}

	@Test
	void createWithInvalidFieldsIs400() throws Exception {
		mockMvc.perform(post("/api/v1/applications/mybudget/clients").contentType(MediaType.APPLICATION_JSON)
				.content("{\"clientId\": \"Web App\", \"name\": \"Web\", \"redirectUris\": [], \"scopes\": [\"openid\"]}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors.clientId.code").value("Pattern"))
				.andExpect(jsonPath("$.errors.redirectUris.code").value("NotEmpty"));
		verify(clientService, never()).create(any(), any());
	}

	@Test
	void createWithAnInvalidRedirectUriIs422() throws Exception {
		when(clientService.create(eq("mybudget"), any())).thenThrow(new BusinessRuleException(
				"client.invalidRedirectUri", "Invalid redirect URI: myapp://cb", Map.of("uri", "myapp://cb")));

		mockMvc.perform(post("/api/v1/applications/mybudget/clients").contentType(MediaType.APPLICATION_JSON)
				.content("{\"clientId\": \"mybudget-web\", \"name\": \"Web\", \"redirectUris\": [\"myapp://cb\"], \"scopes\": [\"openid\"]}"))
				.andExpect(status().isUnprocessableContent())
				.andExpect(jsonPath("$.code").value("client.invalidRedirectUri"))
				.andExpect(jsonPath("$.args.uri").value("myapp://cb"));
	}

	@Test
	void updateReturnsTheClient() throws Exception {
		when(clientService.update("mybudget", "mybudget-web",
				new ClientUpdateRequest("Web", List.of(WEB), List.of(WEB), List.of("openid", "email"))))
				.thenReturn(client());

		mockMvc.perform(put("/api/v1/applications/mybudget/clients/mybudget-web").contentType(MediaType.APPLICATION_JSON)
				.content("{\"name\": \"Web\", \"redirectUris\": [\"" + WEB + "\"], \"postLogoutRedirectUris\": [\"" + WEB
						+ "\"], \"scopes\": [\"openid\", \"email\"]}"))
				.andExpect(status().isOk());
	}

	@Test
	void deleteIs204() throws Exception {
		mockMvc.perform(delete("/api/v1/applications/mybudget/clients/mybudget-web"))
				.andExpect(status().isNoContent());

		verify(clientService).delete("mybudget", "mybudget-web");
	}

	private static ClientResponse client() {
		return new ClientResponse("mybudget-web", "Web", new ApplicationSummaryResponse("mybudget", "My Budget"),
				List.of(WEB), List.of(), List.of("openid"), Instant.parse("2026-12-15T10:00:00Z"));
	}
}
