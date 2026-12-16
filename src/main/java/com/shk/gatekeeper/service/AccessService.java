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
import com.shk.gatekeeper.entity.User;
import com.shk.gatekeeper.entity.UserAccess;
import com.shk.gatekeeper.exception.BusinessRuleException;
import com.shk.gatekeeper.exception.ResourceNotFoundException;
import com.shk.gatekeeper.mapper.UserMapper;
import com.shk.gatekeeper.repository.ApplicationRepository;
import com.shk.gatekeeper.repository.UserAccessRepository;
import com.shk.gatekeeper.repository.UserRepository;

/**
 * The access rule, in one place: a user can use a client's application only while the user is
 * active and has a grant for that application. Checked when tokens are issued
 * ({@link TokenClaimsCustomizer}) and, to show the "waiting for access" page instead of sending
 * the user back to the app, before the authorization endpoint
 * ({@code AccessPendingFilter}).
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
	private final UserRepository userRepository;
	private final UserMapper userMapper;
	private final CurrentUser currentUser;

	public AccessService(ApplicationRepository applicationRepository, UserAccessRepository userAccessRepository,
			UserRepository userRepository, UserMapper userMapper, CurrentUser currentUser) {
		this.applicationRepository = applicationRepository;
		this.userAccessRepository = userAccessRepository;
		this.userRepository = userRepository;
		this.userMapper = userMapper;
		this.currentUser = currentUser;
	}

	/**
	 * The user's access to the application of a registered client (Spring's internal client id,
	 * not the {@code client_id}); empty when the user is inactive, unknown, must change their
	 * password first (after an admin's reset) or has no grant.
	 *
	 * @throws OAuth2AuthenticationException {@code invalid_client} if the client belongs to no
	 *         application, or to a closed one: such a client can't get tokens
	 */
	public Optional<ClientAccess> findAccess(UUID userId, String registeredClientId) {
		Application application = applicationRepository.findByRegisteredClientId(registeredClientId)
				.orElseThrow(() -> new OAuth2AuthenticationException(new OAuth2Error(OAuth2ErrorCodes.INVALID_CLIENT,
						"The client does not belong to any application", null)));
		if (!application.isActive()) {
			throw new OAuth2AuthenticationException(new OAuth2Error(OAuth2ErrorCodes.INVALID_CLIENT,
					"The client's application is closed", null));
		}
		boolean allowed = userRepository.findById(userId)
				.map(user -> user.isActive() && !user.isPasswordChangeRequired())
				.orElse(false);
		if (!allowed) {
			return Optional.empty();
		}
		return userAccessRepository.findByUserIdAndApplicationId(userId, application.getId())
				.map(access -> new ClientAccess(application.getCode(), new ArrayList<>(access.getRoles())));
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
		log.info("Access roles changed: userId={}, application={}, roles={}, by={}", userId, applicationCode, roles,
				actor());
		return userMapper.toAccessResponse(access);
	}

	/** Removes a user's access to an application (the grant is deleted). */
	@Transactional
	public void revoke(UUID userId, String applicationCode) {
		UserAccess access = findGrant(userId, applicationCode);
		checkNotLastAdmin(access);
		userAccessRepository.delete(access);
		log.info("Access revoked: userId={}, application={}, by={}", userId, applicationCode, actor());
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

	private Application findApplication(String code) {
		return applicationRepository.findByCode(code)
				.orElseThrow(() -> new ResourceNotFoundException("Application", code));
	}

	/** Role names without surrounding spaces and duplicates, in the given order. */
	private static List<String> normalizeRoles(List<String> roles) {
		return new ArrayList<>(new LinkedHashSet<>(roles.stream().map(String::strip).toList()));
	}

	private String actor() {
		return currentUser.id().map(UUID::toString).orElse("system");
	}
}
