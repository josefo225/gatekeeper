package com.shk.gatekeeper.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.test.util.ReflectionTestUtils;

import com.shk.gatekeeper.entity.Application;
import com.shk.gatekeeper.entity.User;
import com.shk.gatekeeper.entity.UserAccess;
import com.shk.gatekeeper.repository.ApplicationRepository;
import com.shk.gatekeeper.repository.UserAccessRepository;
import com.shk.gatekeeper.repository.UserRepository;
import com.shk.gatekeeper.service.AccessService.ClientAccess;

@ExtendWith(MockitoExtension.class)
class AccessServiceTest {

	private static final UUID USER_ID = UUID.randomUUID();
	private static final String CLIENT = "client-internal-id";

	@Mock
	private ApplicationRepository applicationRepository;

	@Mock
	private UserAccessRepository userAccessRepository;

	@Mock
	private UserRepository userRepository;

	@InjectMocks
	private AccessService service;

	@Test
	void anActiveUserWithAGrantHasAccessWithTheirRoles() {
		when(applicationRepository.findByRegisteredClientId(CLIENT)).thenReturn(Optional.of(mybudget()));
		when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user(true)));
		when(userAccessRepository.findByUserIdAndApplicationId(USER_ID, 7L)).thenReturn(Optional.of(grant("USER", "OWNER")));

		Optional<ClientAccess> access = service.findAccess(USER_ID, CLIENT);

		assertThat(access).isPresent();
		assertThat(access.get().applicationCode()).isEqualTo("mybudget");
		assertThat(access.get().roles()).containsExactly("USER", "OWNER");
	}

	@Test
	void anActiveUserWithoutAGrantHasNoAccess() {
		when(applicationRepository.findByRegisteredClientId(CLIENT)).thenReturn(Optional.of(mybudget()));
		when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user(true)));
		when(userAccessRepository.findByUserIdAndApplicationId(USER_ID, 7L)).thenReturn(Optional.empty());

		assertThat(service.findAccess(USER_ID, CLIENT)).isEmpty();
	}

	@Test
	void anInactiveUserHasNoAccessEvenWithAGrant() {
		when(applicationRepository.findByRegisteredClientId(CLIENT)).thenReturn(Optional.of(mybudget()));
		when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user(false)));

		assertThat(service.findAccess(USER_ID, CLIENT)).isEmpty();
		verifyNoInteractions(userAccessRepository);
	}

	@Test
	void anUnknownUserHasNoAccess() {
		when(applicationRepository.findByRegisteredClientId(CLIENT)).thenReturn(Optional.of(mybudget()));
		when(userRepository.findById(USER_ID)).thenReturn(Optional.empty());

		assertThat(service.findAccess(USER_ID, CLIENT)).isEmpty();
	}

	@Test
	void aClientWithoutAnApplicationIsInvalid() {
		when(applicationRepository.findByRegisteredClientId(CLIENT)).thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.findAccess(USER_ID, CLIENT))
				.isInstanceOf(OAuth2AuthenticationException.class)
				.extracting(e -> ((OAuth2AuthenticationException) e).getError().getErrorCode())
				.isEqualTo("invalid_client");
	}

	private static Application mybudget() {
		Application application = new Application();
		ReflectionTestUtils.setField(application, "id", 7L);
		application.setCode("mybudget");
		return application;
	}

	private static User user(boolean active) {
		User user = new User();
		user.setId(USER_ID);
		user.setActive(active);
		return user;
	}

	private static UserAccess grant(String... roles) {
		UserAccess access = new UserAccess();
		access.setUserId(USER_ID);
		access.setApplicationId(7L);
		access.setRoles(List.of(roles));
		return access;
	}
}
