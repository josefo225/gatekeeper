package com.shk.gatekeeper.dto.request;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Changes a user's email (their login name) and name. */
public record UserUpdateRequest(
		@NotBlank @Email @Size(max = 254) String email,
		@NotBlank @Size(max = 100) String name,
		@NotNull Long version) {

	/** Spaces around the email and name are dropped before validation. */
	public UserUpdateRequest {
		email = email == null ? null : email.strip();
		name = name == null ? null : name.strip();
	}
}
