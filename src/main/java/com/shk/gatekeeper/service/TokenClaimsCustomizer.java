package com.shk.gatekeeper.service;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.core.oidc.OidcScopes;
import org.springframework.security.oauth2.core.oidc.StandardClaimNames;
import org.springframework.security.oauth2.core.oidc.endpoint.OidcParameterNames;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.security.oauth2.server.authorization.token.JwtEncodingContext;
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenCustomizer;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.shk.gatekeeper.entity.Application;
import com.shk.gatekeeper.repository.ApplicationRepository;
import com.shk.gatekeeper.repository.UserAccessRepository;
import com.shk.gatekeeper.repository.UserRepository;

/**
 * gatekeeper's claims, added to the tokens Spring Authorization Server signs.
 * <ul>
 * <li><b>Access token:</b> {@code aud} = the code of the client's application (apps check it
 * is theirs) and {@code roles} = the user's roles in that application only ({@code []}
 * without a grant). {@code sub} is already the user id: the logged-in name is the id.</li>
 * <li><b>ID token</b> (and so {@code userinfo}): {@code email} with the {@code email} scope,
 * {@code name} with the {@code profile} scope. Its {@code aud} stays the client id (OIDC).</li>
 * </ul>
 */
@Service
@Transactional(readOnly = true)
public class TokenClaimsCustomizer implements OAuth2TokenCustomizer<JwtEncodingContext> {

	static final String ROLES_CLAIM = "roles";

	private final ApplicationRepository applicationRepository;
	private final UserAccessRepository userAccessRepository;
	private final UserRepository userRepository;

	public TokenClaimsCustomizer(ApplicationRepository applicationRepository,
			UserAccessRepository userAccessRepository, UserRepository userRepository) {
		this.applicationRepository = applicationRepository;
		this.userAccessRepository = userAccessRepository;
		this.userRepository = userRepository;
	}

	@Override
	public void customize(JwtEncodingContext context) {
		UUID userId = UUID.fromString(context.getPrincipal().getName());
		if (OAuth2TokenType.ACCESS_TOKEN.equals(context.getTokenType())) {
			Application application = application(context.getRegisteredClient().getId());
			// ArrayList, not List.of: Spring stores the claims as JSON in oauth2_authorization and
			// its Jackson allowlist refuses the JDK's immutable lists when reading them back.
			ArrayList<String> roles = userAccessRepository.findByUserIdAndApplicationId(userId, application.getId())
					.map(access -> new ArrayList<>(access.getRoles()))
					.orElseGet(ArrayList::new);
			context.getClaims()
					.audience(new ArrayList<>(List.of(application.getCode())))
					.claim(ROLES_CLAIM, roles);
		} else if (OidcParameterNames.ID_TOKEN.equals(context.getTokenType().getValue())) {
			userRepository.findById(userId).ifPresent(user -> {
				if (context.getAuthorizedScopes().contains(OidcScopes.EMAIL)) {
					context.getClaims().claim(StandardClaimNames.EMAIL, user.getEmail());
				}
				if (context.getAuthorizedScopes().contains(OidcScopes.PROFILE)) {
					context.getClaims().claim(StandardClaimNames.NAME, user.getName());
				}
			});
		}
	}

	/** Every client belongs to an application; one that doesn't can't get tokens. */
	private Application application(String registeredClientId) {
		return applicationRepository.findByRegisteredClientId(registeredClientId)
				.orElseThrow(() -> new OAuth2AuthenticationException(new OAuth2Error(OAuth2ErrorCodes.INVALID_CLIENT,
						"The client does not belong to any application", null)));
	}
}
