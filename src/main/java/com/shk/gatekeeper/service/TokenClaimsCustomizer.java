package com.shk.gatekeeper.service;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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

import com.shk.gatekeeper.repository.UserRepository;
import com.shk.gatekeeper.service.AccessService.ClientAccess;

/**
 * gatekeeper's claims, added to the tokens Spring Authorization Server signs, and the access
 * check that guards them.
 * <ul>
 * <li><b>Access token:</b> only issued while the user is active and has a grant for the
 * client's application ({@link AccessService}); otherwise the token request fails with
 * {@code invalid_grant}. This runs for every token, so it also covers refreshes. Claims:
 * {@code aud} = the application's code (apps check it is theirs) and {@code roles} = the
 * user's roles in that application only. {@code sub} is already the user id: the logged-in
 * name is the id.</li>
 * <li><b>ID token</b> (and so {@code userinfo}): {@code email} with the {@code email} scope,
 * {@code name} with the {@code profile} scope. Its {@code aud} stays the client id (OIDC).</li>
 * </ul>
 */
@Service
@Transactional(readOnly = true)
public class TokenClaimsCustomizer implements OAuth2TokenCustomizer<JwtEncodingContext> {

	private static final Logger log = LoggerFactory.getLogger(TokenClaimsCustomizer.class);

	static final String ROLES_CLAIM = "roles";

	private final AccessService accessService;
	private final UserRepository userRepository;

	public TokenClaimsCustomizer(AccessService accessService, UserRepository userRepository) {
		this.accessService = accessService;
		this.userRepository = userRepository;
	}

	@Override
	public void customize(JwtEncodingContext context) {
		UUID userId = UUID.fromString(context.getPrincipal().getName());
		if (OAuth2TokenType.ACCESS_TOKEN.equals(context.getTokenType())) {
			ClientAccess access = accessService.findAccess(userId, context.getRegisteredClient().getId())
					.orElseThrow(() -> noAccess(userId, context.getRegisteredClient().getClientId()));
			// ArrayList, not List.of: Spring stores the claims as JSON in oauth2_authorization and
			// its Jackson allowlist refuses the JDK's immutable lists when reading them back.
			context.getClaims()
					.audience(new ArrayList<>(List.of(access.applicationCode())))
					.claim(ROLES_CLAIM, access.roles());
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

	private OAuth2AuthenticationException noAccess(UUID userId, String clientId) {
		log.info("Token refused, no access: userId={}, clientId={}", userId, clientId);
		return new OAuth2AuthenticationException(new OAuth2Error(OAuth2ErrorCodes.INVALID_GRANT,
				"The user has no access to this application", null));
	}
}
