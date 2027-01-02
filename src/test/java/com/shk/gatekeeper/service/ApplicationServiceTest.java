package com.shk.gatekeeper.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.orm.ObjectOptimisticLockingFailureException;

import com.shk.gatekeeper.config.CurrentUser;
import com.shk.gatekeeper.dto.request.ApplicationActiveRequest;
import com.shk.gatekeeper.dto.request.ApplicationCreateRequest;
import com.shk.gatekeeper.dto.request.ApplicationRolesRequest;
import com.shk.gatekeeper.dto.request.ApplicationUpdateRequest;
import com.shk.gatekeeper.dto.response.ApplicationResponse;
import com.shk.gatekeeper.entity.Application;
import com.shk.gatekeeper.exception.BusinessRuleException;
import com.shk.gatekeeper.exception.ResourceNotFoundException;
import com.shk.gatekeeper.mapper.ApplicationMapper;
import com.shk.gatekeeper.repository.ApplicationRepository;

@ExtendWith(MockitoExtension.class)
class ApplicationServiceTest {

	@Mock
	private ApplicationRepository applicationRepository;

	@Mock
	private ApplicationMapper applicationMapper;

	@Mock
	private CurrentUser currentUser;

	@InjectMocks
	private ApplicationService service;

	private final ApplicationResponse response = new ApplicationResponse("mybudget", "My Budget", true, null, false,
			List.of(), 0, null, null, null);

	@BeforeEach
	void actingAdmin() {
		lenient().when(currentUser.id()).thenReturn(Optional.of(UUID.randomUUID()));
	}

	@Test
	void searchPassesTheFiltersWithABlankNameIgnored() {
		Pageable pageable = PageRequest.of(0, 20);
		Application application = application("mybudget", true, 0);
		when(applicationRepository.search("budget", true, pageable)).thenReturn(new PageImpl<>(List.of(application)));
		when(applicationMapper.toResponse(application)).thenReturn(response);

		assertThat(service.search(" budget ", true, pageable).getContent()).containsExactly(response);

		when(applicationRepository.search(null, null, pageable)).thenReturn(Page.empty());
		assertThat(service.search("  ", null, pageable)).isEmpty();
	}

	@Test
	void getReturnsTheApplicationOr404() {
		Application application = application("mybudget", true, 0);
		when(applicationRepository.findByCode("mybudget")).thenReturn(Optional.of(application));
		when(applicationMapper.toResponse(application)).thenReturn(response);
		assertThat(service.get("mybudget")).isSameAs(response);

		when(applicationRepository.findByCode("shop")).thenReturn(Optional.empty());
		assertThatThrownBy(() -> service.get("shop"))
				.isInstanceOf(ResourceNotFoundException.class)
				.hasFieldOrPropertyWithValue("code", "application.notFound")
				.hasFieldOrPropertyWithValue("args", Map.of("id", "shop"));
	}

	@Test
	void createSavesTheApplication() {
		ApplicationCreateRequest request = new ApplicationCreateRequest("mybudget", "My Budget");
		Application application = application("mybudget", true, 0);
		when(applicationRepository.existsByCode("mybudget")).thenReturn(false);
		when(applicationMapper.toEntity(request)).thenReturn(application);
		when(applicationMapper.toResponse(application)).thenReturn(response);

		assertThat(service.create(request)).isSameAs(response);

		verify(applicationRepository).saveAndFlush(application);
	}

	@Test
	void createWithATakenCodeIs422AndSavesNothing() {
		when(applicationRepository.existsByCode("mybudget")).thenReturn(true);

		assertThatThrownBy(() -> service.create(new ApplicationCreateRequest("mybudget", "My Budget")))
				.isInstanceOf(BusinessRuleException.class)
				.hasFieldOrPropertyWithValue("code", "application.codeTaken")
				.hasFieldOrPropertyWithValue("args", Map.of("code", "mybudget"));
		verify(applicationRepository, never()).saveAndFlush(any());
	}

	@Test
	void updateRenamesTheApplication() {
		Application application = application("mybudget", true, 3);
		ApplicationUpdateRequest request = new ApplicationUpdateRequest("Budget", 3L);
		when(applicationRepository.findByCode("mybudget")).thenReturn(Optional.of(application));

		service.update("mybudget", request);

		verify(applicationMapper).update(request, application);
		verify(applicationRepository).saveAndFlush(application);
	}

	@Test
	void updateWithAStaleVersionIs409AndSavesNothing() {
		when(applicationRepository.findByCode("mybudget")).thenReturn(Optional.of(application("mybudget", true, 3)));

		assertThatThrownBy(() -> service.update("mybudget", new ApplicationUpdateRequest("Budget", 2L)))
				.isInstanceOf(ObjectOptimisticLockingFailureException.class);
		verify(applicationMapper, never()).update(any(), any());
		verify(applicationRepository, never()).saveAndFlush(any());
	}

	@Test
	void setActiveClosesTheApplication() {
		Application application = application("mybudget", true, 3);
		when(applicationRepository.findByCode("mybudget")).thenReturn(Optional.of(application));

		service.setActive("mybudget", new ApplicationActiveRequest(false, 3L));

		assertThat(application.isActive()).isFalse();
		verify(applicationRepository).saveAndFlush(application);
	}

	@Test
	void setActiveToTheCurrentValueSavesNothing() {
		when(applicationRepository.findByCode("mybudget")).thenReturn(Optional.of(application("mybudget", true, 3)));

		service.setActive("mybudget", new ApplicationActiveRequest(true, 3L));

		verify(applicationRepository, never()).saveAndFlush(any());
	}

	@Test
	void setActiveWithAStaleVersionIs409AndSavesNothing() {
		Application application = application("mybudget", true, 3);
		when(applicationRepository.findByCode("mybudget")).thenReturn(Optional.of(application));

		assertThatThrownBy(() -> service.setActive("mybudget", new ApplicationActiveRequest(false, 1L)))
				.isInstanceOf(ObjectOptimisticLockingFailureException.class);
		assertThat(application.isActive()).isTrue();
		verify(applicationRepository, never()).saveAndFlush(any());
	}

	@Test
	void gatekeeperCantBeClosed() {
		Application gatekeeper = application("gatekeeper", true, 0);
		when(applicationRepository.findByCode("gatekeeper")).thenReturn(Optional.of(gatekeeper));

		assertThatThrownBy(() -> service.setActive("gatekeeper", new ApplicationActiveRequest(false, 0L)))
				.isInstanceOf(BusinessRuleException.class)
				.hasFieldOrPropertyWithValue("code", "application.gatekeeperRequired");
		assertThat(gatekeeper.isActive()).isTrue();
		verify(applicationRepository, never()).saveAndFlush(any());
	}

	@Test
	void updateRolesReplacesTheThreeSettings() {
		Application application = application("tetrapod", true, 3);
		when(applicationRepository.findByCode("tetrapod")).thenReturn(Optional.of(application));

		service.updateRoles("tetrapod", new ApplicationRolesRequest("PLAYER", true, List.of(" ORGANIZER ", "ORGANIZER"), 3L));

		assertThat(application.getDefaultRole()).isEqualTo("PLAYER");
		assertThat(application.isAutomaticAccess()).isTrue();
		assertThat(application.getRequestableRoles()).containsExactly("ORGANIZER");
		verify(applicationRepository).saveAndFlush(application);

		service.updateRoles("tetrapod", new ApplicationRolesRequest(null, false, List.of(), 3L));

		assertThat(application.getDefaultRole()).isNull();
		assertThat(application.isAutomaticAccess()).isFalse();
		assertThat(application.getRequestableRoles()).isEmpty();
	}

	@Test
	void gatekeeperNeverGetsAutomaticOrRequestableRoles() {
		Application gatekeeper = application("gatekeeper", true, 0);
		when(applicationRepository.findByCode("gatekeeper")).thenReturn(Optional.of(gatekeeper));

		for (ApplicationRolesRequest request : List.of(new ApplicationRolesRequest("ADMIN", true, List.of(), 0L),
				new ApplicationRolesRequest("ADMIN", false, List.of(), 0L),
				new ApplicationRolesRequest(null, false, List.of("ADMIN"), 0L))) {
			assertThatThrownBy(() -> service.updateRoles("gatekeeper", request))
					.isInstanceOf(BusinessRuleException.class)
					.hasFieldOrPropertyWithValue("code", "application.gatekeeperRoles");
		}
		assertThat(gatekeeper.getDefaultRole()).isNull();
		assertThat(gatekeeper.getRequestableRoles()).isEmpty();
		verify(applicationRepository, never()).saveAndFlush(any());
	}

	@Test
	void automaticAccessNeedsADefaultRole() {
		when(applicationRepository.findByCode("tetrapod")).thenReturn(Optional.of(application("tetrapod", true, 0)));

		assertThatThrownBy(() -> service.updateRoles("tetrapod", new ApplicationRolesRequest("  ", true, List.of(), 0L)))
				.isInstanceOf(BusinessRuleException.class)
				.hasFieldOrPropertyWithValue("code", "application.defaultRoleRequired");
		verify(applicationRepository, never()).saveAndFlush(any());
	}

	@Test
	void updateRolesWithAStaleVersionIs409AndSavesNothing() {
		when(applicationRepository.findByCode("tetrapod")).thenReturn(Optional.of(application("tetrapod", true, 3)));

		assertThatThrownBy(() -> service.updateRoles("tetrapod", new ApplicationRolesRequest("PLAYER", true, List.of(), 2L)))
				.isInstanceOf(ObjectOptimisticLockingFailureException.class);
		verify(applicationRepository, never()).saveAndFlush(any());
	}

	private static Application application(String code, boolean active, long version) {
		Application application = new Application();
		application.setCode(code);
		application.setName(code);
		application.setActive(active);
		application.setVersion(version);
		return application;
	}
}
