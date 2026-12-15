package com.shk.gatekeeper.dto.request;

import java.util.List;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * A new OAuth2 client (always public, with PKCE). The {@code clientId} never changes. Spring
 * stores each URI list in one 1000-character column, hence at most 5 URIs of 190 characters.
 */
public record ClientCreateRequest(
		@NotBlank @Pattern(regexp = "[a-z0-9][a-z0-9-]{1,99}") String clientId,
		@NotBlank @Size(max = 200) String name,
		@NotEmpty @Size(max = 5) List<@NotBlank @Size(max = 190) String> redirectUris,
		@Size(max = 5) List<@NotBlank @Size(max = 190) String> postLogoutRedirectUris,
		@NotEmpty @Size(max = 3) List<@NotBlank String> scopes) {

	public ClientCreateRequest {
		postLogoutRedirectUris = postLogoutRedirectUris == null ? List.of() : postLogoutRedirectUris;
	}
}
