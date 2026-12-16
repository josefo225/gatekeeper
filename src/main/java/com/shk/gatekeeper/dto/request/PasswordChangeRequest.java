package com.shk.gatekeeper.dto.request;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * The "change password" form, shown during login when an admin has reset the password. The
 * current (temporary) password is asked again, so an old session can't set a new password
 * without knowing it. Passwords are never trimmed, never shown back and never printed.
 */
public record PasswordChangeRequest(

		@NotEmpty(message = "Enter your current password.")
		String currentPassword,

		@NotNull(message = "Enter a new password.")
		@Size(min = 12, max = 128, message = "The password must have between 12 and 128 characters.")
		String newPassword,

		String confirmation) {

	/** An empty form, for the first time the page is shown. */
	public static PasswordChangeRequest empty() {
		return new PasswordChangeRequest("", "", "");
	}

	/** Without the passwords. */
	@Override
	public String toString() {
		return "PasswordChangeRequest[]";
	}
}
