package com.shk.gatekeeper.dto.request;

import java.util.List;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

/**
 * Replaces a client's name, URIs and scopes (see {@link ClientCreateRequest}). No version:
 * Spring's client table has none, so the last change wins.
 */
public record ClientUpdateRequest(
		@NotBlank @Size(max = 200) String name,
		@NotEmpty @Size(max = 5) List<@NotBlank @Size(max = 190) String> redirectUris,
		@Size(max = 5) List<@NotBlank @Size(max = 190) String> postLogoutRedirectUris,
		@NotEmpty @Size(max = 3) List<@NotBlank String> scopes) {

	public ClientUpdateRequest {
		postLogoutRedirectUris = postLogoutRedirectUris == null ? List.of() : postLogoutRedirectUris;
	}
}
