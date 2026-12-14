package com.shk.gatekeeper.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.test.util.ReflectionTestUtils;

import com.shk.gatekeeper.entity.Application;
import com.shk.gatekeeper.repository.ApplicationRepository;

@ExtendWith(MockitoExtension.class)
class LocalClientsInitializerTest {

	private static final Duration TTL = Duration.ofMinutes(10);

	@Mock
	private RegisteredClientRepository registeredClientRepository;

	@Mock
	private ApplicationRepository applicationRepository;

	private LocalClientsInitializer initializer() {
		return new LocalClientsInitializer(registeredClientRepository, applicationRepository, TTL);
	}

	@Test
	void registersThePostmanClientAndLinksItToTheGatekeeperApplication() {
		Application gatekeeper = new Application();
		ReflectionTestUtils.setField(gatekeeper, "id", 1L);
		when(registeredClientRepository.findByClientId("postman")).thenReturn(null);
		when(applicationRepository.findByCode("gatekeeper")).thenReturn(Optional.of(gatekeeper));

		initializer().run(null);

		ArgumentCaptor<RegisteredClient> saved = ArgumentCaptor.forClass(RegisteredClient.class);
		verify(registeredClientRepository).save(saved.capture());
		verify(applicationRepository).addClient(saved.getValue().getId(), 1L);
	}

	@Test
	void doesNothingWhenTheClientExists() {
		when(registeredClientRepository.findByClientId("postman")).thenReturn(LocalClientsInitializer.postmanClient(TTL));

		initializer().run(null);

		verify(registeredClientRepository, never()).save(any());
		verify(applicationRepository, never()).addClient(anyString(), anyLong());
	}

	@Test
	void failsWithoutTheGatekeeperApplication() {
		when(registeredClientRepository.findByClientId("postman")).thenReturn(null);
		when(applicationRepository.findByCode("gatekeeper")).thenReturn(Optional.empty());

		assertThatThrownBy(() -> initializer().run(null)).isInstanceOf(IllegalStateException.class);
	}

	@Test
	void thePostmanClientIsPublicWithPkceNoConsentAndTheConfiguredTtl() {
		RegisteredClient client = LocalClientsInitializer.postmanClient(TTL);

		assertThat(client.getClientAuthenticationMethods()).containsExactly(ClientAuthenticationMethod.NONE);
		assertThat(client.getClientSecret()).isNull();
		assertThat(client.getAuthorizationGrantTypes()).containsExactly(AuthorizationGrantType.AUTHORIZATION_CODE);
		assertThat(client.getClientSettings().isRequireProofKey()).isTrue();
		assertThat(client.getClientSettings().isRequireAuthorizationConsent()).isFalse();
		assertThat(client.getTokenSettings().getAccessTokenTimeToLive()).isEqualTo(TTL);
		assertThat(client.getRedirectUris()).containsExactly("https://oauth.pstmn.io/v1/callback");
		assertThat(client.getScopes()).containsExactlyInAnyOrder("openid", "profile", "email");
	}
}
