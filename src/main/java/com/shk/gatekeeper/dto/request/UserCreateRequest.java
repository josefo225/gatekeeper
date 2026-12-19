package com.shk.gatekeeper.dto.request;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * A new user created by an admin, with the temporary password the admin gives them (they must
 * change it at the first login). The password is never trimmed, returned, logged or printed.
 */
public record UserCreateRequest(
		@NotBlank @Email @Size(max = 254) String email,
		@NotBlank @Size(max = 100) String name,
		@NotNull @Size(min = 12, max = 128) String temporaryPassword) {

	/** Spaces around the email and name are dropped before validation (never in the password). */
	public UserCreateRequest {
		email = email == null ? null : email.strip();
		name = name == null ? null : name.strip();
	}

	/** Without the password (nor personal data). */
	@Override
	public String toString() {
		return "UserCreateRequest[]";
	}
}
