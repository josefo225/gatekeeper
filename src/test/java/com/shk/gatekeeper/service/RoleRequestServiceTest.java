package com.shk.gatekeeper.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.doThrow;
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
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.util.ReflectionTestUtils;

import com.shk.gatekeeper.config.CurrentUser;
import com.shk.gatekeeper.dto.request.RoleRequestApprovedRequest;
import com.shk.gatekeeper.dto.response.RoleRequestResponse;
import com.shk.gatekeeper.entity.Application;
import com.shk.gatekeeper.entity.RoleRequest;
import com.shk.gatekeeper.entity.RoleRequestStatus;
import com.shk.gatekeeper.entity.User;
import com.shk.gatekeeper.entity.UserAccess;
import com.shk.gatekeeper.exception.BusinessRuleException;
import com.shk.gatekeeper.exception.ResourceNotFoundException;
import com.shk.gatekeeper.mapper.RoleRequestMapper;
import com.shk.gatekeeper.repository.ApplicationRepository;
import com.shk.gatekeeper.repository.RoleRequestRepository;
import com.shk.gatekeeper.service.RoleRequestService.RoleOffer;
import com.shk.gatekeeper.service.RoleRequestService.State;

@ExtendWith(MockitoExtension.class)
class RoleRequestServiceTest {

	private static final UUID USER_ID = UUID.randomUUID();

	@Mock
	private RoleRequestRepository roleRequestRepository;

	@Mock
	private ApplicationRepository applicationRepository;

	@Mock
	private AccessService accessService;

	@Mock
	private RoleRequestMapper roleRequestMapper;

	@Mock
	private CurrentUser currentUser;

	@InjectMocks
	private RoleRequestService service;

	private final Application tetrapod = tetrapod();

	@BeforeEach
	void setUp() {
		lenient().when(currentUser.id()).thenReturn(Optional.of(UUID.randomUUID()));
		lenient().when(applicationRepository.findByCode("tetrapod")).thenReturn(Optional.of(tetrapod));
		lenient().when(accessService.canUseApps(USER_ID)).thenReturn(true);
	}

	// --- The page ---

	@Test
	void aPlayerCanAskToBeAnOrganizer() {
		hasRoles("PLAYER");
		when(roleRequestRepository.insertIfMissing(USER_ID, 9L, "ORGANIZER", "I run a shop", false)).thenReturn(1);

		assertThat(service.open(USER_ID, "tetrapod", "ORGANIZER")).contains(new RoleOffer("Tetrapod", State.AVAILABLE));
		verify(roleRequestRepository, never()).insertIfMissing(any(), any(), any(), any(), anyBoolean());

		assertThat(service.ask(USER_ID, "tetrapod", "ORGANIZER", "I run a shop"))
				.contains(new RoleOffer("Tetrapod", State.REQUESTED));
		verify(roleRequestRepository).insertIfMissing(USER_ID, 9L, "ORGANIZER", "I run a shop", false);
		verify(accessService, never()).addRole(any(), any(), any());
	}

	@Test
	void aNewUserWhoWaitsForTheAccessCanAskToo() {
		when(accessService.findOrGiveAccess(USER_ID, tetrapod)).thenReturn(Optional.empty());

		assertThat(service.open(USER_ID, "tetrapod", "ORGANIZER")).contains(new RoleOffer("Tetrapod", State.AVAILABLE));
	}

	@Test
	void onlyTheApplicationsOwnListCanBeAskedFor() {
		when(applicationRepository.findByCode("gatekeeper")).thenReturn(Optional.of(application("gatekeeper")));
		when(applicationRepository.findByCode("shop")).thenReturn(Optional.empty());

		for (String[] link : new String[][] { { "tetrapod", "ADMIN" }, { "tetrapod", "organizer" }, { "tetrapod", null },
				{ "gatekeeper", "ADMIN" }, { "shop", "ORGANIZER" }, { null, null } }) {
			assertThat(service.open(USER_ID, link[0], link[1])).isEmpty();
			assertThat(service.ask(USER_ID, link[0], link[1], null)).isEmpty();
		}
		verifyNoInteractions(roleRequestRepository);
		verify(accessService, never()).findOrGiveAccess(any(), any());
	}

	@Test
	void nothingCanBeAskedInAClosedApplicationOrByAUserWhoCantUseApps() {
		tetrapod.setActive(false);
		assertThat(service.ask(USER_ID, "tetrapod", "ORGANIZER", null)).isEmpty();

		tetrapod.setActive(true);
		when(accessService.canUseApps(USER_ID)).thenReturn(false);
		assertThat(service.ask(USER_ID, "tetrapod", "ORGANIZER", null)).isEmpty();
		verifyNoInteractions(roleRequestRepository);
	}

	@Test
	void waitingAndRejectedRequestsLookTheSameAndCantBeSentAgain() {
		hasRoles("PLAYER");
		for (RoleRequestStatus status : RoleRequestStatus.values()) {
			when(roleRequestRepository.findByUserIdAndApplicationIdAndRole(USER_ID, 9L, "ORGANIZER"))
					.thenReturn(Optional.of(request(status)));

			assertThat(service.open(USER_ID, "tetrapod", "ORGANIZER")).contains(new RoleOffer("Tetrapod", State.REQUESTED));
			assertThat(service.ask(USER_ID, "tetrapod", "ORGANIZER", null)).contains(new RoleOffer("Tetrapod", State.REQUESTED));
		}
		verify(roleRequestRepository, never()).insertIfMissing(any(), any(), any(), any(), anyBoolean());
	}

	@Test
	void askingForTheDefaultRoleIsAskingToEnter() {
		when(accessService.findOrGiveAccess(USER_ID, tetrapod)).thenReturn(Optional.empty());

		service.ask(USER_ID, "tetrapod", "PLAYER", null);

		verify(roleRequestRepository).insertIfMissing(USER_ID, 9L, "PLAYER", null, true);
	}

	@Test
	void aUserWithTheRoleOrWhoseAccessWasRemovedCantAsk() {
		hasRoles("PLAYER", "ORGANIZER");
		assertThat(service.ask(USER_ID, "tetrapod", "ORGANIZER", null)).contains(new RoleOffer("Tetrapod", State.GRANTED));

		hasRoles();
		assertThat(service.ask(USER_ID, "tetrapod", "ORGANIZER", null)).contains(new RoleOffer("Tetrapod", State.BLOCKED));
		verifyNoInteractions(roleRequestRepository);
	}

	// --- Admin API ---

	@Test
	void searchPassesTheFiltersWithABlankApplicationIgnored() {
		Pageable pageable = PageRequest.of(0, 20);
		RoleRequest request = request(RoleRequestStatus.PENDING);
		RoleRequestResponse response = response();
		when(roleRequestRepository.search(RoleRequestStatus.PENDING, "tetrapod", pageable))
				.thenReturn(new PageImpl<>(List.of(request)));
		when(roleRequestMapper.toResponse(request)).thenReturn(response);
		assertThat(service.search(RoleRequestStatus.PENDING, " tetrapod ", pageable).getContent()).containsExactly(response);

		when(roleRequestRepository.search(null, null, pageable)).thenReturn(new PageImpl<>(List.of()));
		assertThat(service.search(null, " ", pageable)).isEmpty();
	}

	@Test
	void approvingGivesTheRoleAlsoAfterARejection() {
		for (RoleRequestStatus before : List.of(RoleRequestStatus.PENDING, RoleRequestStatus.REJECTED)) {
			RoleRequest request = existing(before);

			service.setApproved(5L, new RoleRequestApprovedRequest(true, 2L));

			assertThat(request.getStatus()).isEqualTo(RoleRequestStatus.APPROVED);
			verify(accessService).addRole(request.getUser(), tetrapod, "ORGANIZER");
			verify(roleRequestRepository).saveAndFlush(request);
		}
	}

	@Test
	void rejectingGivesNothing() {
		RoleRequest request = existing(RoleRequestStatus.PENDING);

		service.setApproved(5L, new RoleRequestApprovedRequest(false, 2L));

		assertThat(request.getStatus()).isEqualTo(RoleRequestStatus.REJECTED);
		verify(roleRequestRepository).saveAndFlush(request);
		verifyNoInteractions(accessService);
	}

	@Test
	void anApprovedRequestIsFinal() {
		existing(RoleRequestStatus.APPROVED);

		for (boolean approved : new boolean[] { true, false }) {
			assertThatThrownBy(() -> service.setApproved(5L, new RoleRequestApprovedRequest(approved, 2L)))
					.isInstanceOf(BusinessRuleException.class).hasFieldOrPropertyWithValue("code", "roleRequest.approved");
		}
		verifyNoInteractions(accessService);
		verify(roleRequestRepository, never()).saveAndFlush(any());
	}

	@Test
	void approvingForAUserWhoseAccessWasRemovedChangesNothing() {
		RoleRequest request = existing(RoleRequestStatus.PENDING);
		doThrow(new BusinessRuleException("roleRequest.accessRemoved", "", Map.of()))
				.when(accessService).addRole(any(), any(), any());

		assertThatThrownBy(() -> service.setApproved(5L, new RoleRequestApprovedRequest(true, 2L)))
				.isInstanceOf(BusinessRuleException.class);
		assertThat(request.getStatus()).isEqualTo(RoleRequestStatus.PENDING);
		verify(roleRequestRepository, never()).saveAndFlush(any());
	}

	@Test
	void aStaleVersionIs409AndAnUnknownRequest404() {
		existing(RoleRequestStatus.PENDING);
		assertThatThrownBy(() -> service.setApproved(5L, new RoleRequestApprovedRequest(true, 1L)))
				.isInstanceOf(ObjectOptimisticLockingFailureException.class);

		when(roleRequestRepository.findById(6L)).thenReturn(Optional.empty());
		assertThatThrownBy(() -> service.setApproved(6L, new RoleRequestApprovedRequest(true, 1L)))
				.isInstanceOf(ResourceNotFoundException.class).hasFieldOrPropertyWithValue("code", "roleRequest.notFound");
		verifyNoInteractions(accessService);
		verify(roleRequestRepository, never()).saveAndFlush(any());
	}

	private void hasRoles(String... roles) {
		UserAccess access = new UserAccess();
		access.setRoles(new ArrayList<>(List.of(roles)));
		lenient().when(accessService.findOrGiveAccess(USER_ID, tetrapod)).thenReturn(Optional.of(access));
	}

	/** A request at version 2 that the admin opens. */
	private RoleRequest existing(RoleRequestStatus status) {
		RoleRequest request = request(status);
		when(roleRequestRepository.findById(5L)).thenReturn(Optional.of(request));
		return request;
	}

	private RoleRequest request(RoleRequestStatus status) {
		User user = new User();
		user.setId(USER_ID);
		RoleRequest request = new RoleRequest();
		request.setUser(user);
		request.setApplication(tetrapod);
		request.setRole("ORGANIZER");
		request.setStatus(status);
		request.setVersion(2);
		return request;
	}

	private static RoleRequestResponse response() {
		return new RoleRequestResponse(5L, null, null, "ORGANIZER", null, RoleRequestStatus.PENDING, 2, null, null, null);
	}

	private static Application tetrapod() {
		Application application = application("tetrapod");
		application.setName("Tetrapod");
		application.setDefaultRole("PLAYER");
		application.setRequestableRoles(new ArrayList<>(List.of("ORGANIZER", "PLAYER")));
		return application;
	}

	private static Application application(String code) {
		Application application = new Application();
		ReflectionTestUtils.setField(application, "id", 9L);
		application.setCode(code);
		return application;
	}
}
