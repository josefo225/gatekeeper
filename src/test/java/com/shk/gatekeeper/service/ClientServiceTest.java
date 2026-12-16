package com.shk.gatekeeper.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.test.util.ReflectionTestUtils;

import com.shk.gatekeeper.config.CurrentUser;
import com.shk.gatekeeper.dto.request.ClientCreateRequest;
import com.shk.gatekeeper.dto.request.ClientUpdateRequest;
import com.shk.gatekeeper.dto.response.ApplicationSummaryResponse;
import com.shk.gatekeeper.dto.response.ClientResponse;
import com.shk.gatekeeper.entity.Application;
import com.shk.gatekeeper.exception.BusinessRuleException;
import com.shk.gatekeeper.exception.ResourceNotFoundException;
import com.shk.gatekeeper.mapper.ApplicationMapper;
import com.shk.gatekeeper.repository.ApplicationRepository;

class ClientServiceTest {

	private static final Duration TTL = Duration.ofMinutes(10);
	private static final Duration REFRESH_TTL = Duration.ofDays(30);
	private static final String WEB = "https://budget.example.com/callback";

	private final RegisteredClientRepository registeredClientRepository = mock(RegisteredClientRepository.class);
	private final ApplicationRepository applicationRepository = mock(ApplicationRepository.class);
	private final ApplicationMapper applicationMapper = mock(ApplicationMapper.class);
	private final JdbcOperations jdbcOperations = mock(JdbcOperations.class);
	private final CurrentUser currentUser = mock(CurrentUser.class);
	private final ClientService service = new ClientService(registeredClientRepository, applicationRepository,
			applicationMapper, jdbcOperations, currentUser, TTL, REFRESH_TTL);

	private final Application mybudget = application(7L, "mybudget", true);

	@BeforeEach
	void setUp() {
		lenient().when(currentUser.id()).thenReturn(Optional.of(UUID.randomUUID()));
		lenient().when(applicationRepository.findByCode("mybudget")).thenReturn(Optional.of(mybudget));
		lenient().when(applicationMapper.toSummary(any())).thenReturn(new ApplicationSummaryResponse("mybudget", "My Budget"));
	}

	// --- Redirect URIs ---

	@ParameterizedTest
	@ValueSource(strings = { "https://budget.example.com/callback", "http://localhost:5173/callback",
			"http://127.0.0.1:8080/cb", "http://[::1]/cb", "com.example.budget:/callback",
			"com.example.budget://callback?x=1" })
	void acceptsWebLoopbackAndNativeRedirectUris(String uri) {
		assertThat(ClientService.isValidRedirectUri(uri)).isTrue();
	}

	@ParameterizedTest
	@ValueSource(strings = { "/callback", "budget.example.com/callback", "http://budget.example.com/callback",
			"https://budget.example.com/callback#done", "https://a.example.com/cb,https://b.example.com/cb",
			"javascript:alert(1)", "myapp://callback", "https:///callback", "https://exa mple.com/" })
	void refusesOtherRedirectUris(String uri) {
		assertThat(ClientService.isValidRedirectUri(uri)).isFalse();
	}

	// --- List and get ---

	@Test
	void listReturnsTheApplicationsClientsSortedByClientId() {
		RegisteredClient web = client("id-web", "mybudget-web");
		RegisteredClient mobile = client("id-mobile", "mybudget-mobile");
		when(applicationRepository.findRegisteredClientIds(7L)).thenReturn(List.of("id-web", "id-mobile"));
		when(registeredClientRepository.findById("id-web")).thenReturn(web);
		when(registeredClientRepository.findById("id-mobile")).thenReturn(mobile);

		assertThat(service.list("mybudget")).extracting(ClientResponse::clientId)
				.containsExactly("mybudget-mobile", "mybudget-web");
	}

	@Test
	void getReturnsTheClientWithItsSettings() {
		existing(client("id-web", "mybudget-web"), mybudget);

		ClientResponse response = service.get("mybudget", "mybudget-web");

		assertThat(response.clientId()).isEqualTo("mybudget-web");
		assertThat(response.application().code()).isEqualTo("mybudget");
		assertThat(response.redirectUris()).containsExactly(WEB);
		assertThat(response.scopes()).containsExactly("email", "openid", "profile");
	}

	@Test
	void aClientOfAnotherApplicationIs404() {
		existing(client("id-shop", "shop-web"), application(9L, "shop", true));

		assertThatThrownBy(() -> service.get("mybudget", "shop-web"))
				.isInstanceOf(ResourceNotFoundException.class)
				.hasFieldOrPropertyWithValue("code", "client.notFound")
				.hasFieldOrPropertyWithValue("args", Map.of("id", "shop-web"));
	}

	@Test
	void anUnknownClientOrApplicationIs404() {
		when(registeredClientRepository.findByClientId("nope")).thenReturn(null);
		assertThatThrownBy(() -> service.get("mybudget", "nope"))
				.isInstanceOf(ResourceNotFoundException.class).hasFieldOrPropertyWithValue("code", "client.notFound");

		when(applicationRepository.findByCode("shop")).thenReturn(Optional.empty());
		assertThatThrownBy(() -> service.list("shop"))
				.isInstanceOf(ResourceNotFoundException.class).hasFieldOrPropertyWithValue("code", "application.notFound");
	}

	// --- Create ---

	@Test
	void createRegistersAPublicPkceClientAndLinksIt() {
		service.create("mybudget", new ClientCreateRequest("mybudget-web", "My Budget web",
				List.of(WEB, " " + WEB), List.of("https://budget.example.com/"), List.of("openid", "profile")));

		ArgumentCaptor<RegisteredClient> saved = ArgumentCaptor.forClass(RegisteredClient.class);
		verify(registeredClientRepository).save(saved.capture());
		RegisteredClient client = saved.getValue();
		assertThat(client.getClientId()).isEqualTo("mybudget-web");
		assertThat(client.getClientSecret()).isNull();
		assertThat(client.getClientAuthenticationMethods()).containsExactly(ClientAuthenticationMethod.NONE);
		assertThat(client.getAuthorizationGrantTypes()).containsExactlyInAnyOrder(AuthorizationGrantType.AUTHORIZATION_CODE,
				AuthorizationGrantType.REFRESH_TOKEN);
		assertThat(client.getRedirectUris()).containsExactly(WEB);
		assertThat(client.getPostLogoutRedirectUris()).containsExactly("https://budget.example.com/");
		assertThat(client.getScopes()).containsExactlyInAnyOrder("openid", "profile");
		assertThat(client.getClientSettings().isRequireProofKey()).isTrue();
		assertThat(client.getClientSettings().isRequireAuthorizationConsent()).isFalse();
		assertThat(client.getTokenSettings().getAccessTokenTimeToLive()).isEqualTo(TTL);
		assertThat(client.getTokenSettings().getRefreshTokenTimeToLive()).isEqualTo(REFRESH_TTL);
		assertThat(client.getTokenSettings().isReuseRefreshTokens()).isFalse();
		assertThat(client.getClientIdIssuedAt()).isNotNull();
		verify(applicationRepository).addClient(client.getId(), 7L);
	}

	@Test
	void createOnAClosedApplicationIs422() {
		when(applicationRepository.findByCode("old")).thenReturn(Optional.of(application(8L, "old", false)));

		assertThatThrownBy(() -> service.create("old", request("old-web", List.of(WEB), List.of("openid"))))
				.isInstanceOf(BusinessRuleException.class).hasFieldOrPropertyWithValue("code", "application.inactive");
		verifyNothingSaved();
	}

	@Test
	void createWithATakenClientIdIs422() {
		when(registeredClientRepository.findByClientId("mybudget-web")).thenReturn(client("id-web", "mybudget-web"));

		assertThatThrownBy(() -> service.create("mybudget", request("mybudget-web", List.of(WEB), List.of("openid"))))
				.isInstanceOf(BusinessRuleException.class)
				.hasFieldOrPropertyWithValue("code", "client.clientIdTaken")
				.hasFieldOrPropertyWithValue("args", Map.of("clientId", "mybudget-web"));
		verifyNothingSaved();
	}

	@Test
	void createWithAnInvalidRedirectUriIs422() {
		assertThatThrownBy(() -> service.create("mybudget",
				request("mybudget-web", List.of("http://budget.example.com/cb"), List.of("openid"))))
				.isInstanceOf(BusinessRuleException.class)
				.hasFieldOrPropertyWithValue("code", "client.invalidRedirectUri")
				.hasFieldOrPropertyWithValue("args", Map.of("uri", "http://budget.example.com/cb"));
		verifyNothingSaved();
	}

	@Test
	void createWithAnUnknownScopeOrWithoutOpenidIs422() {
		assertThatThrownBy(() -> service.create("mybudget", request("mybudget-web", List.of(WEB), List.of("openid", "admin"))))
				.isInstanceOf(BusinessRuleException.class)
				.hasFieldOrPropertyWithValue("code", "client.invalidScope")
				.hasFieldOrPropertyWithValue("args", Map.of("scope", "admin"));
		assertThatThrownBy(() -> service.create("mybudget", request("mybudget-web", List.of(WEB), List.of("profile"))))
				.isInstanceOf(BusinessRuleException.class)
				.hasFieldOrPropertyWithValue("args", Map.of("scope", "openid"));
		verifyNothingSaved();
	}

	// --- Update and delete ---

	@Test
	void updateReplacesNameUrisAndScopesAndKeepsTheRest() {
		RegisteredClient existing = client("id-web", "mybudget-web");
		existing(existing, mybudget);

		service.update("mybudget", "mybudget-web", new ClientUpdateRequest("Renamed",
				List.of("https://new.example.com/cb"), null, List.of("openid")));

		ArgumentCaptor<RegisteredClient> saved = ArgumentCaptor.forClass(RegisteredClient.class);
		verify(registeredClientRepository).save(saved.capture());
		RegisteredClient client = saved.getValue();
		assertThat(client.getId()).isEqualTo("id-web");
		assertThat(client.getClientId()).isEqualTo("mybudget-web");
		assertThat(client.getClientName()).isEqualTo("Renamed");
		assertThat(client.getRedirectUris()).containsExactly("https://new.example.com/cb");
		assertThat(client.getPostLogoutRedirectUris()).isEmpty();
		assertThat(client.getScopes()).containsExactly("openid");
		assertThat(client.getClientSettings().isRequireProofKey()).isTrue();
		assertThat(client.getTokenSettings()).isEqualTo(existing.getTokenSettings());
	}

	@Test
	void updateWithAnInvalidRedirectUriSavesNothing() {
		existing(client("id-web", "mybudget-web"), mybudget);

		assertThatThrownBy(() -> service.update("mybudget", "mybudget-web",
				new ClientUpdateRequest("Renamed", List.of("myapp://cb"), List.of(), List.of("openid"))))
				.isInstanceOf(BusinessRuleException.class).hasFieldOrPropertyWithValue("code", "client.invalidRedirectUri");
		verify(registeredClientRepository, never()).save(any());
	}

	@Test
	void deleteRemovesTheLinkTheAuthorizationsAndTheClient() {
		existing(client("id-web", "mybudget-web"), mybudget);

		service.delete("mybudget", "mybudget-web");

		verify(jdbcOperations).update("DELETE FROM application_client WHERE registered_client_id = ?", "id-web");
		verify(jdbcOperations).update("DELETE FROM oauth2_authorization WHERE registered_client_id = ?", "id-web");
		verify(jdbcOperations).update("DELETE FROM oauth2_authorization_consent WHERE registered_client_id = ?", "id-web");
		verify(jdbcOperations).update("DELETE FROM oauth2_registered_client WHERE id = ?", "id-web");
	}

	@Test
	void deleteOfAnUnknownClientDeletesNothing() {
		when(registeredClientRepository.findByClientId("nope")).thenReturn(null);

		assertThatThrownBy(() -> service.delete("mybudget", "nope")).isInstanceOf(ResourceNotFoundException.class);
		verify(jdbcOperations, never()).update(anyString(), any(Object[].class));
	}

	private void existing(RegisteredClient client, Application owner) {
		when(registeredClientRepository.findByClientId(client.getClientId())).thenReturn(client);
		when(applicationRepository.findByRegisteredClientId(client.getId())).thenReturn(Optional.of(owner));
	}

	private void verifyNothingSaved() {
		verify(registeredClientRepository, never()).save(any());
		verify(applicationRepository, never()).addClient(anyString(), anyLong());
	}

	private static ClientCreateRequest request(String clientId, List<String> redirectUris, List<String> scopes) {
		return new ClientCreateRequest(clientId, "A client", redirectUris, null, scopes);
	}

	private static RegisteredClient client(String id, String clientId) {
		return RegisteredClient.withId(id)
				.clientId(clientId)
				.clientName(clientId)
				.clientAuthenticationMethod(ClientAuthenticationMethod.NONE)
				.authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
				.redirectUri(WEB)
				.scope("openid").scope("profile").scope("email")
				.build();
	}

	private static Application application(Long id, String code, boolean active) {
		Application application = new Application();
		ReflectionTestUtils.setField(application, "id", id);
		application.setCode(code);
		application.setName(code);
		application.setActive(active);
		return application;
	}
}
