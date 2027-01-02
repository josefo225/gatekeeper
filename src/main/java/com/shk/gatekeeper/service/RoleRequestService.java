package com.shk.gatekeeper.service;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.shk.gatekeeper.config.CurrentUser;
import com.shk.gatekeeper.dto.request.RoleRequestApprovedRequest;
import com.shk.gatekeeper.dto.response.RoleRequestResponse;
import com.shk.gatekeeper.entity.Application;
import com.shk.gatekeeper.entity.RoleRequest;
import com.shk.gatekeeper.entity.RoleRequestStatus;
import com.shk.gatekeeper.entity.UserAccess;
import com.shk.gatekeeper.exception.BusinessRuleException;
import com.shk.gatekeeper.exception.ResourceNotFoundException;
import com.shk.gatekeeper.mapper.RoleRequestMapper;
import com.shk.gatekeeper.repository.ApplicationRepository;
import com.shk.gatekeeper.repository.RoleRequestRepository;

/**
 * The roles users ask for: the page where they ask, and the admin API that lists the requests and
 * approves or rejects them. Asking never gives the role asked for: only an admin does, and the
 * role goes through {@link AccessService}. The requests for an application's default role are
 * created there too, at the login.
 */
@Service
@Transactional(readOnly = true)
public class RoleRequestService {

	private static final Logger log = LoggerFactory.getLogger(RoleRequestService.class);

	/** What the page shows. */
	public enum State {
		/** The user can send the request. */
		AVAILABLE,
		/** Already asked: waiting and rejected look the same to the user. */
		REQUESTED,
		/** The user has the role. */
		GRANTED,
		/** The user's access to the application was removed: only an admin gives it back. */
		BLOCKED
	}

	/** A role a user may ask for, and where they are with it. */
	public record RoleOffer(String applicationName, State state) {
	}

	private final RoleRequestRepository roleRequestRepository;
	private final ApplicationRepository applicationRepository;
	private final AccessService accessService;
	private final RoleRequestMapper roleRequestMapper;
	private final CurrentUser currentUser;

	public RoleRequestService(RoleRequestRepository roleRequestRepository, ApplicationRepository applicationRepository,
			AccessService accessService, RoleRequestMapper roleRequestMapper, CurrentUser currentUser) {
		this.roleRequestRepository = roleRequestRepository;
		this.applicationRepository = applicationRepository;
		this.accessService = accessService;
		this.roleRequestMapper = roleRequestMapper;
		this.currentUser = currentUser;
	}

	/**
	 * Opens the page for a role; empty when it can't be asked for. The application and the role
	 * come from a link the user can change, so only the application's own list counts. A new user
	 * gets the automatic access first, with the same rule as the login.
	 */
	@Transactional
	public Optional<RoleOffer> open(UUID userId, String applicationCode, String role) {
		return findApplication(userId, applicationCode, role)
				.map(application -> new RoleOffer(application.getName(), state(userId, application, role)));
	}

	/** Sends the request if the user can; otherwise nothing changes. Returns what the page shows next. */
	@Transactional
	public Optional<RoleOffer> ask(UUID userId, String applicationCode, String role, String reason) {
		return findApplication(userId, applicationCode, role).map(application -> {
			State state = state(userId, application, role);
			if (state == State.AVAILABLE) {
				boolean toEnter = role.equals(application.getDefaultRole());
				if (roleRequestRepository.insertIfMissing(userId, application.getId(), role, reason, toEnter) == 1) {
					log.info("Role requested: userId={}, application={}, role={}", userId, applicationCode, role);
				}
				state = State.REQUESTED;
			}
			return new RoleOffer(application.getName(), state);
		});
	}

	/** Requests matching the filters (see {@link RoleRequestRepository#search}); a blank application is ignored. */
	public Page<RoleRequestResponse> search(RoleRequestStatus status, String applicationCode, Pageable pageable) {
		String codeFilter = applicationCode == null || applicationCode.isBlank() ? null : applicationCode.strip();
		return roleRequestRepository.search(status, codeFilter, pageable).map(roleRequestMapper::toResponse);
	}

	/**
	 * Approves (the user gets the role and keeps the ones they had) or rejects. A rejected request
	 * can be approved later; an approved one is final: the role is taken away in the user's access.
	 */
	@Transactional
	public RoleRequestResponse setApproved(Long id, RoleRequestApprovedRequest body) {
		RoleRequest request = roleRequestRepository.findById(id)
				.orElseThrow(() -> new ResourceNotFoundException("RoleRequest", id));
		if (request.getVersion() != body.version()) {
			throw new ObjectOptimisticLockingFailureException(RoleRequest.class, id);
		}
		if (request.getStatus() == RoleRequestStatus.APPROVED) {
			throw new BusinessRuleException("roleRequest.approved",
					"The request is already approved: change the user's roles instead.", Map.of());
		}
		if (body.approved()) {
			accessService.addRole(request.getUser(), request.getApplication(), request.getRole());
		}
		request.setStatus(body.approved() ? RoleRequestStatus.APPROVED : RoleRequestStatus.REJECTED);
		roleRequestRepository.saveAndFlush(request);
		log.info("Role request {}: id={}, userId={}, application={}, role={}, by={}",
				body.approved() ? "approved" : "rejected", id, request.getUser().getId(),
				request.getApplication().getCode(), request.getRole(),
				currentUser.id().map(UUID::toString).orElse("system"));
		return roleRequestMapper.toResponse(request);
	}

	/** The open application, if it lets users ask for this role and the user can use apps at all. */
	private Optional<Application> findApplication(UUID userId, String applicationCode, String role) {
		return applicationRepository.findByCode(applicationCode)
				.filter(application -> application.isActive() && application.getRequestableRoles().contains(role))
				.filter(application -> accessService.canUseApps(userId));
	}

	private State state(UUID userId, Application application, String role) {
		Optional<UserAccess> access = accessService.findOrGiveAccess(userId, application);
		if (access.isPresent() && access.get().getRoles().isEmpty()) {
			return State.BLOCKED;
		}
		if (access.isPresent() && access.get().getRoles().contains(role)) {
			return State.GRANTED;
		}
		return roleRequestRepository.findByUserIdAndApplicationIdAndRole(userId, application.getId(), role).isPresent()
				? State.REQUESTED
				: State.AVAILABLE;
	}
}
