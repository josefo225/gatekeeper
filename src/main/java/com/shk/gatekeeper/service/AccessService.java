package com.shk.gatekeeper.service;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.orm.ObjectOptimisticLockingFailureException;

import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.shk.gatekeeper.config.CurrentUser;
import com.shk.gatekeeper.dto.request.UserAccessCreateRequest;
import com.shk.gatekeeper.dto.request.UserAccessUpdateRequest;
import com.shk.gatekeeper.dto.response.UserAccessResponse;
import com.shk.gatekeeper.entity.Application;
import com.shk.gatekeeper.entity.RoleRequest;
import com.shk.gatekeeper.entity.RoleRequestStatus;
import com.shk.gatekeeper.entity.User;
import com.shk.gatekeeper.entity.UserAccess;
import com.shk.gatekeeper.exception.BusinessRuleException;
import com.shk.gatekeeper.exception.ResourceNotFoundException;
import com.shk.gatekeeper.mapper.UserMapper;
import com.shk.gatekeeper.repository.ApplicationRepository;
import com.shk.gatekeeper.repository.RoleRequestRepository;
import com.shk.gatekeeper.repository.UserAccessRepository;
import com.shk.gatekeeper.repository.UserRepository;

/**
 * The access rule, in one place: a user can use a client's application only while the user is
 * active and has a grant with roles for that application. Checked when tokens are issued
 * ({@link TokenClaimsCustomizer}) and, to show the "waiting for access" page instead of sending
 * the user back to the app, before the authorization endpoint
 * ({@code AccessPendingFilter}).
 * <p>
 * A new user in an application with a default role gets it at the login, or waits for an admin
 * with a role request, depending on the application's automatic access. Only for users with
 * nothing in the application: whoever an admin rejected or removed never gets back in alone.
 * <p>
 * Also the admin API's grants: grant, change the roles, revoke. A change applies to the next
 * token (refresh or login), within the access token's lifetime. The last active admin can't lose
 * {@code ADMIN} on {@code gatekeeper}, or nobody could manage gatekeeper any more.
 */
@Service
@Transactional(readOnly = true)
public class AccessService {

	private static final Logger log = LoggerFactory.getLogger(AccessService.class);

	/** gatekeeper's own application and the role its admin API needs. */
	static final String GATEKEEPER_APPLICATION = "gatekeeper";
	static final String ADMIN_ROLE = "ADMIN";

	/**
	 * A user's access to a client's application.
	 *
	 * @param roles an {@link ArrayList}: it goes into token claims, which Spring stores as JSON
	 *        and its Jackson allowlist refuses the JDK's immutable lists
	 */
	public record ClientAccess(String applicationCode, ArrayList<String> roles) {
	}

	private final ApplicationRepository applicationRepository;
	private final UserAccessRepository userAccessRepository;
	private final RoleRequestRepository roleRequestRepository;
	private final UserRepository userRepository;
	private final UserMapper userMapper;
	private final CurrentUser currentUser;

	public AccessService(ApplicationRepository applicationRepository, UserAccessRepository userAccessRepository,
			RoleRequestRepository roleRequestRepository, UserRepository userRepository, UserMapper userMapper,
			CurrentUser currentUser) {
		this.applicationRepository = applicationRepository;
		this.userAccessRepository = userAccessRepository;
		this.roleRequestRepository = roleRequestRepository;
		this.userRepository = userRepository;
		this.userMapper = userMapper;
		this.currentUser = currentUser;
	}

	/**
	 * The user's access to the application of a registered client (Spring's internal client id,
	 * not the {@code client_id}); empty when the user can't use apps ({@link #canUseApps}) or has
	 * no grant with roles.
	 *
	 * @throws OAuth2AuthenticationException {@code invalid_client} if the client belongs to no
	 *         application, or to a closed one: such a client can't get tokens
	 */
	public Optional<ClientAccess> findAccess(UUID userId, String registeredClientId) {
		Application application = findClientApplication(registeredClientId);
		if (!canUseApps(userId)) {
			return Optional.empty();
		}
		return userAccessRepository.findByUserIdAndApplicationId(userId, application.getId())
				.filter(access -> !access.getRoles().isEmpty())
				.map(access -> new ClientAccess(application.getCode(), new ArrayList<>(access.getRoles())));
	}

	/**
	 * A user logs in to a client's application: whether they have access. A new user in an
	 * application with a default role gets it now (automatic access), or a request for it is
	 * created and they wait for an admin.
	 *
	 * @throws OAuth2AuthenticationException as {@link #findAccess}
	 */
	@Transactional
	public boolean enter(UUID userId, String registeredClientId) {
		Application application = findClientApplication(registeredClientId);
		if (!canUseApps(userId)) {
			return false;
		}
		Optional<UserAccess> access = findOrGiveAccess(userId, application);
		String role = application.getDefaultRole();
		if (access.isEmpty() && role != null && !application.isAutomaticAccess() && !isAnswered(userId, application)
				&& roleRequestRepository.insertIfMissing(userId, application.getId(), role, null, true) == 1) {
			log.info("Access requested: userId={}, application={}, role={}", userId, application.getCode(), role);
		}
		return access.filter(grant -> !grant.getRoles().isEmpty()).isPresent();
	}

	/**
	 * The user's grant for an application (without roles if their access was removed). A user with
	 * none gets the default role first when the access is automatic, unless an admin already
	 * answered them.
	 */
	@Transactional
	public Optional<UserAccess> findOrGiveAccess(UUID userId, Application application) {
		Optional<UserAccess> access = userAccessRepository.findByUserIdAndApplicationId(userId, application.getId());
		String role = application.getDefaultRole();
		if (access.isPresent() || role == null || !application.isAutomaticAccess() || isAnswered(userId, application)) {
			return access;
		}
		if (userAccessRepository.insertIfMissing(userId, application.getId(), role) == 1) {
			closeRequests(userId, application, List.of(role));
			log.info("Access granted: userId={}, application={}, roles=[{}], by=automatic", userId, application.getCode(), role);
		}
		return userAccessRepository.findByUserIdAndApplicationId(userId, application.getId());
	}

	/**
	 * Whether an admin already decided that this user, who has no grant, stays out. An approved
	 * request (for any role) means that the access it gave was removed later. A rejected one counts
	 * if it was to enter, or is for the default role of now; not for another role (e.g. {@code ORGANIZER}).
	 */
	private boolean isAnswered(UUID userId, Application application) {
		return roleRequestRepository.findByUserIdAndApplicationId(userId, application.getId()).stream()
				.anyMatch(request -> request.getStatus() == RoleRequestStatus.APPROVED
						|| request.getStatus() == RoleRequestStatus.REJECTED
								&& (request.isToEnter() || request.getRole().equals(application.getDefaultRole())));
	}

	/** Whether the user can use any app at all: active, and with no pending password change. */
	public boolean canUseApps(UUID userId) {
		return userRepository.findById(userId)
				.map(user -> user.isActive() && !user.isPasswordChangeRequired())
				.orElse(false);
	}

	/**
	 * Adds a role an admin approved, keeping the ones the user had. A new user also gets the
	 * application's default role. Refused when their access was removed: approving an old request
	 * must not give it back by accident.
	 */
	@Transactional
	public void addRole(User user, Application application, String role) {
		UserAccess access = userAccessRepository.findByUserIdAndApplicationId(user.getId(), application.getId())
				.orElse(null);
		List<String> roles = new ArrayList<>();
		if (access == null) {
			access = new UserAccess();
			access.setUser(user);
			access.setApplication(application);
			if (application.getDefaultRole() != null) {
				roles.add(application.getDefaultRole());
			}
		} else if (access.getRoles().isEmpty()) {
			throw new BusinessRuleException("roleRequest.accessRemoved",
					"The user's access to " + application.getCode() + " was removed: give it back first.",
					Map.of("applicationCode", application.getCode()));
		} else {
			roles.addAll(access.getRoles());
		}
		roles.add(role);
		access.setRoles(normalizeRoles(roles));
		userAccessRepository.saveAndFlush(access);
		closeRequests(user.getId(), application, access.getRoles());
		log.info("Access role added: userId={}, application={}, roles={}, by={}", user.getId(), application.getCode(),
				access.getRoles(), actor());
	}

	/** Gives a user access to an application. */
	@Transactional
	public UserAccessResponse grant(UUID userId, UserAccessCreateRequest request) {
		User user = userRepository.findById(userId).orElseThrow(() -> new ResourceNotFoundException("User", userId));
		Application application = findApplication(request.applicationCode());
		if (userAccessRepository.existsByUserIdAndApplicationId(userId, application.getId())) {
			throw new BusinessRuleException("access.exists", "The user already has access to " + application.getCode(),
					Map.of("applicationCode", application.getCode()));
		}
		UserAccess access = new UserAccess();
		access.setUser(user);
		access.setApplication(application);
		access.setRoles(normalizeRoles(request.roles()));
		userAccessRepository.saveAndFlush(access);
		closeRequests(userId, application, access.getRoles());
		log.info("Access granted: userId={}, application={}, roles={}, by={}", userId, application.getCode(),
				access.getRoles(), actor());
		return userMapper.toAccessResponse(access);
	}

	/** Replaces the role names of a user's grant. */
	@Transactional
	public UserAccessResponse changeRoles(UUID userId, String applicationCode, UserAccessUpdateRequest request) {
		UserAccess access = findGrant(userId, applicationCode);
		if (access.getVersion() != request.version()) {
			throw new ObjectOptimisticLockingFailureException(UserAccess.class, access.getId());
		}
		List<String> roles = normalizeRoles(request.roles());
		if (!roles.contains(ADMIN_ROLE)) {
			checkNotLastAdmin(access);
		}
		access.setRoles(roles);
		userAccessRepository.saveAndFlush(access);
		closeRequests(userId, access.getApplication(), roles);
		log.info("Access roles changed: userId={}, application={}, roles={}, by={}", userId, applicationCode, roles,
				actor());
		return userMapper.toAccessResponse(access);
	}

	/**
	 * Removes a user's access to an application. The grant is deleted, except in an application
	 * with a default role: there it stays without roles, so the user isn't a new one at the next
	 * login, which would give the access back (or ask for it again).
	 */
	@Transactional
	public void revoke(UUID userId, String applicationCode) {
		UserAccess access = findGrant(userId, applicationCode);
		checkNotLastAdmin(access);
		if (access.getApplication().getDefaultRole() == null) {
			userAccessRepository.delete(access);
		} else {
			access.setRoles(new ArrayList<>());
			userAccessRepository.saveAndFlush(access);
		}
		log.info("Access revoked: userId={}, application={}, by={}", userId, applicationCode, actor());
	}

	/** The user has these roles now, whoever gave them: their requests for them have nothing left to approve. */
	private void closeRequests(UUID userId, Application application, List<String> roles) {
		roleRequestRepository.findByUserIdAndApplicationId(userId, application.getId()).stream()
				.filter(request -> roles.contains(request.getRole()))
				.forEach(request -> request.setStatus(RoleRequestStatus.APPROVED));
	}

	/** Refuses to take ADMIN on gatekeeper away from the last active admin. */
	private void checkNotLastAdmin(UserAccess access) {
		boolean isAdminGrant = GATEKEEPER_APPLICATION.equals(access.getApplication().getCode())
				&& access.getRoles().contains(ADMIN_ROLE);
		if (isAdminGrant && !userAccessRepository.existsOtherActiveAdmin(access.getUser().getId())) {
			throw new BusinessRuleException("access.lastAdmin",
					"gatekeeper needs at least one active admin: grant ADMIN to someone else first.", Map.of());
		}
	}

	/** The grant, or 404 naming what is missing: the user, the application or the grant itself. */
	private UserAccess findGrant(UUID userId, String applicationCode) {
		if (!userRepository.existsById(userId)) {
			throw new ResourceNotFoundException("User", userId);
		}
		Application application = findApplication(applicationCode);
		return userAccessRepository.findByUserIdAndApplicationId(userId, application.getId())
				.orElseThrow(() -> new ResourceNotFoundException("Access", applicationCode));
	}

	/** A registered client's open application, or {@code invalid_client}. */
	private Application findClientApplication(String registeredClientId) {
		Application application = applicationRepository.findByRegisteredClientId(registeredClientId)
				.orElseThrow(() -> new OAuth2AuthenticationException(new OAuth2Error(OAuth2ErrorCodes.INVALID_CLIENT,
						"The client does not belong to any application", null)));
		if (!application.isActive()) {
			throw new OAuth2AuthenticationException(new OAuth2Error(OAuth2ErrorCodes.INVALID_CLIENT,
					"The client's application is closed", null));
		}
		return application;
	}

	private Application findApplication(String code) {
		return applicationRepository.findByCode(code)
				.orElseThrow(() -> new ResourceNotFoundException("Application", code));
	}

	/** Role names without surrounding spaces and duplicates, in the given order. */
	static List<String> normalizeRoles(List<String> roles) {
		return new ArrayList<>(new LinkedHashSet<>(roles.stream().map(String::strip).toList()));
	}

	private String actor() {
		return currentUser.id().map(UUID::toString).orElse("system");
	}
}
