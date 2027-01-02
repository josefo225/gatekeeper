package com.shk.gatekeeper.dto.request;

import java.util.List;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * How users get roles in an application without an admin writing them: the role of a new user
 * ({@code null}: an admin grants every access by hand), whether they get it at once or wait for
 * an admin, and the roles users may ask for.
 */
public record ApplicationRolesRequest(
		@Size(max = 50) String defaultRole,
		@NotNull Boolean automaticAccess,
		@NotNull @Size(max = 20) List<@NotBlank @Size(max = 50) String> requestableRoles,
		@NotNull Long version) {

	public ApplicationRolesRequest {
		defaultRole = defaultRole == null || defaultRole.isBlank() ? null : defaultRole.strip();
	}
}
