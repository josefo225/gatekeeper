package com.shk.gatekeeper.dto.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * An admin's password reset: the temporary password the admin gives the user, who must change
 * it at the next login. Never trimmed, returned, logged or printed.
 */
public record PasswordResetRequest(
		@NotNull @Size(min = 12, max = 128) String temporaryPassword,
		@NotNull Long version) {

	/** Without the password. */
	@Override
	public String toString() {
		return "PasswordResetRequest[version=" + version + "]";
	}
}
