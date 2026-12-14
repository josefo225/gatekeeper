package com.shk.gatekeeper.service;

import java.util.ArrayList;
import java.util.Optional;
import java.util.UUID;

import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.shk.gatekeeper.entity.Application;
import com.shk.gatekeeper.repository.ApplicationRepository;
import com.shk.gatekeeper.repository.UserAccessRepository;
import com.shk.gatekeeper.repository.UserRepository;

/**
 * The access rule, in one place: a user can use a client's application only while the user is
 * active and has a grant for that application. Checked when tokens are issued
 * ({@link TokenClaimsCustomizer}) and, to show the "waiting for access" page instead of sending
 * the user back to the app, before the authorization endpoint
 * ({@code AccessPendingFilter}).
 */
@Service
@Transactional(readOnly = true)
public class AccessService {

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

	public AccessService(ApplicationRepository applicationRepository, UserAccessRepository userAccessRepository,
			UserRepository userRepository) {
		this.applicationRepository = applicationRepository;
		this.userAccessRepository = userAccessRepository;
		this.userRepository = userRepository;
	}

	/**
	 * The user's access to the application of a registered client (Spring's internal client id,
	 * not the {@code client_id}); empty when the user is inactive, unknown or has no grant.
	 *
	 * @throws OAuth2AuthenticationException {@code invalid_client} if the client belongs to no
	 *         application: such a client can't get tokens
	 */
	public Optional<ClientAccess> findAccess(UUID userId, String registeredClientId) {
		Application application = applicationRepository.findByRegisteredClientId(registeredClientId)
				.orElseThrow(() -> new OAuth2AuthenticationException(new OAuth2Error(OAuth2ErrorCodes.INVALID_CLIENT,
						"The client does not belong to any application", null)));
		boolean active = userRepository.findById(userId).map(user -> user.isActive()).orElse(false);
		if (!active) {
			return Optional.empty();
		}
		return userAccessRepository.findByUserIdAndApplicationId(userId, application.getId())
				.map(access -> new ClientAccess(application.getCode(), new ArrayList<>(access.getRoles())));
	}
}
