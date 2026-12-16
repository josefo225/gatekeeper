package com.shk.gatekeeper.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.test.util.ReflectionTestUtils;

import com.shk.gatekeeper.config.CurrentUser;
import com.shk.gatekeeper.dto.request.UserAccessCreateRequest;
import com.shk.gatekeeper.dto.request.UserAccessUpdateRequest;
import com.shk.gatekeeper.dto.response.UserAccessResponse;
import com.shk.gatekeeper.entity.Application;
import com.shk.gatekeeper.entity.User;
import com.shk.gatekeeper.entity.UserAccess;
import com.shk.gatekeeper.exception.BusinessRuleException;
import com.shk.gatekeeper.exception.ResourceNotFoundException;
import com.shk.gatekeeper.mapper.UserMapper;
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

	@Mock
	private UserMapper userMapper;

	@Mock
	private CurrentUser currentUser;

	@InjectMocks
	private AccessService service;

	private final UUID adminId = UUID.randomUUID();

	@BeforeEach
	void actingAdmin() {
		lenient().when(currentUser.id()).thenReturn(Optional.of(adminId));
	}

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
	void aUserWhoMustChangeTheirPasswordHasNoAccessEvenWithAGrant() {
		when(applicationRepository.findByRegisteredClientId(CLIENT)).thenReturn(Optional.of(mybudget()));
		User user = user(true);
		user.setPasswordChangeRequired(true);
		when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));

		assertThat(service.findAccess(USER_ID, CLIENT)).isEmpty();
		verifyNoInteractions(userAccessRepository);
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
	void aClientOfAClosedApplicationIsInvalid() {
		Application closed = mybudget();
		closed.setActive(false);
		when(applicationRepository.findByRegisteredClientId(CLIENT)).thenReturn(Optional.of(closed));

		assertThatThrownBy(() -> service.findAccess(USER_ID, CLIENT))
				.isInstanceOf(OAuth2AuthenticationException.class)
				.extracting(e -> ((OAuth2AuthenticationException) e).getError().getErrorCode())
				.isEqualTo("invalid_client");
		verifyNoInteractions(userRepository, userAccessRepository);
	}

	@Test
	void aClientWithoutAnApplicationIsInvalid() {
		when(applicationRepository.findByRegisteredClientId(CLIENT)).thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.findAccess(USER_ID, CLIENT))
				.isInstanceOf(OAuth2AuthenticationException.class)
				.extracting(e -> ((OAuth2AuthenticationException) e).getError().getErrorCode())
				.isEqualTo("invalid_client");
	}

	// --- Admin API: grants ---

	@Test
	void grantSavesTheGrantWithoutDuplicateOrPaddedRoles() {
		when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user(true)));
		when(applicationRepository.findByCode("mybudget")).thenReturn(Optional.of(mybudget()));
		when(userAccessRepository.existsByUserIdAndApplicationId(USER_ID, 7L)).thenReturn(false);
		UserAccessResponse response = response();
		when(userMapper.toAccessResponse(any())).thenReturn(response);

		assertThat(service.grant(USER_ID, new UserAccessCreateRequest("mybudget", List.of("USER", " OWNER ", "USER"))))
				.isSameAs(response);

		ArgumentCaptor<UserAccess> saved = ArgumentCaptor.forClass(UserAccess.class);
		verify(userAccessRepository).saveAndFlush(saved.capture());
		assertThat(saved.getValue().getUser().getId()).isEqualTo(USER_ID);
		assertThat(saved.getValue().getApplication().getCode()).isEqualTo("mybudget");
		assertThat(saved.getValue().getRoles()).containsExactly("USER", "OWNER").isInstanceOf(ArrayList.class);
	}

	@Test
	void grantForAnExistingGrantIs422AndSavesNothing() {
		when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user(true)));
		when(applicationRepository.findByCode("mybudget")).thenReturn(Optional.of(mybudget()));
		when(userAccessRepository.existsByUserIdAndApplicationId(USER_ID, 7L)).thenReturn(true);

		assertThatThrownBy(() -> service.grant(USER_ID, new UserAccessCreateRequest("mybudget", List.of("USER"))))
				.isInstanceOf(BusinessRuleException.class)
				.hasFieldOrPropertyWithValue("code", "access.exists")
				.hasFieldOrPropertyWithValue("args", Map.of("applicationCode", "mybudget"));
		verify(userAccessRepository, never()).saveAndFlush(any());
	}

	@Test
	void grantToAnUnknownUserOrApplicationIs404() {
		when(userRepository.findById(USER_ID)).thenReturn(Optional.empty());
		assertThatThrownBy(() -> service.grant(USER_ID, new UserAccessCreateRequest("mybudget", List.of("USER"))))
				.isInstanceOf(ResourceNotFoundException.class).hasFieldOrPropertyWithValue("code", "user.notFound");

		when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user(true)));
		when(applicationRepository.findByCode("shop")).thenReturn(Optional.empty());
		assertThatThrownBy(() -> service.grant(USER_ID, new UserAccessCreateRequest("shop", List.of("USER"))))
				.isInstanceOf(ResourceNotFoundException.class).hasFieldOrPropertyWithValue("code", "application.notFound");
		verify(userAccessRepository, never()).saveAndFlush(any());
	}

	@Test
	void changeRolesReplacesTheRoles() {
		UserAccess access = existingGrant(mybudget(), "USER");
		when(userMapper.toAccessResponse(access)).thenReturn(response());

		service.changeRoles(USER_ID, "mybudget", new UserAccessUpdateRequest(List.of("OWNER", "OWNER"), 3L));

		assertThat(access.getRoles()).containsExactly("OWNER");
		verify(userAccessRepository).saveAndFlush(access);
	}

	@Test
	void changeRolesWithAStaleVersionIs409AndSavesNothing() {
		UserAccess access = existingGrant(mybudget(), "USER");

		assertThatThrownBy(() -> service.changeRoles(USER_ID, "mybudget", new UserAccessUpdateRequest(List.of("OWNER"), 2L)))
				.isInstanceOf(ObjectOptimisticLockingFailureException.class);
		assertThat(access.getRoles()).containsExactly("USER");
		verify(userAccessRepository, never()).saveAndFlush(any());
	}

	@Test
	void changeRolesOfAMissingGrantIs404() {
		when(userRepository.existsById(USER_ID)).thenReturn(true);
		when(applicationRepository.findByCode("mybudget")).thenReturn(Optional.of(mybudget()));
		when(userAccessRepository.findByUserIdAndApplicationId(USER_ID, 7L)).thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.changeRoles(USER_ID, "mybudget", new UserAccessUpdateRequest(List.of("USER"), 0L)))
				.isInstanceOf(ResourceNotFoundException.class).hasFieldOrPropertyWithValue("code", "access.notFound");
	}

	@Test
	void theLastActiveAdminCantLoseAdminOnGatekeeper() {
		UserAccess access = existingGrant(gatekeeper(), "ADMIN");
		when(userAccessRepository.existsOtherActiveAdmin(USER_ID)).thenReturn(false);

		assertThatThrownBy(() -> service.changeRoles(USER_ID, "gatekeeper", new UserAccessUpdateRequest(List.of("USER"), 3L)))
				.isInstanceOf(BusinessRuleException.class).hasFieldOrPropertyWithValue("code", "access.lastAdmin");
		assertThatThrownBy(() -> service.revoke(USER_ID, "gatekeeper"))
				.isInstanceOf(BusinessRuleException.class).hasFieldOrPropertyWithValue("code", "access.lastAdmin");
		assertThat(access.getRoles()).containsExactly("ADMIN");
		verify(userAccessRepository, never()).saveAndFlush(any());
		verify(userAccessRepository, never()).delete(any());
	}

	@Test
	void anAdminCanLoseAdminWhenAnotherActiveAdminExists() {
		UserAccess access = existingGrant(gatekeeper(), "ADMIN");
		when(userAccessRepository.existsOtherActiveAdmin(USER_ID)).thenReturn(true);

		service.revoke(USER_ID, "gatekeeper");

		verify(userAccessRepository).delete(access);
	}

	@Test
	void keepingAdminNeedsNoOtherAdmin() {
		UserAccess access = existingGrant(gatekeeper(), "ADMIN");

		service.changeRoles(USER_ID, "gatekeeper", new UserAccessUpdateRequest(List.of("ADMIN", "AUDITOR"), 3L));

		assertThat(access.getRoles()).containsExactly("ADMIN", "AUDITOR");
		verify(userAccessRepository, never()).existsOtherActiveAdmin(any());
	}

	@Test
	void revokeDeletesTheGrant() {
		UserAccess access = existingGrant(mybudget(), "USER");

		service.revoke(USER_ID, "mybudget");

		verify(userAccessRepository).delete(access);
		verify(userAccessRepository, never()).existsOtherActiveAdmin(any());
	}

	@Test
	void revokeForAnUnknownUserIs404() {
		when(userRepository.existsById(USER_ID)).thenReturn(false);

		assertThatThrownBy(() -> service.revoke(USER_ID, "mybudget"))
				.isInstanceOf(ResourceNotFoundException.class).hasFieldOrPropertyWithValue("code", "user.notFound");
		verify(userAccessRepository, never()).delete(any());
	}

	/** A grant at version 3 that findGrant finds. */
	private UserAccess existingGrant(Application application, String... roles) {
		UserAccess access = grant(roles);
		access.setApplication(application);
		access.setVersion(3L);
		when(userRepository.existsById(USER_ID)).thenReturn(true);
		when(applicationRepository.findByCode(application.getCode())).thenReturn(Optional.of(application));
		when(userAccessRepository.findByUserIdAndApplicationId(USER_ID, application.getId())).thenReturn(Optional.of(access));
		return access;
	}

	private static UserAccessResponse response() {
		return new UserAccessResponse(null, List.of(), 0, null, null, null);
	}

	private static Application gatekeeper() {
		Application application = new Application();
		ReflectionTestUtils.setField(application, "id", 1L);
		application.setCode("gatekeeper");
		return application;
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
		access.setUser(user(true));
		access.setRoles(new ArrayList<>(List.of(roles)));
		return access;
	}
}
