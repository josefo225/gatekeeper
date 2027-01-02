package com.shk.gatekeeper.dto.request;

import jakarta.validation.constraints.Size;

/**
 * The form of the "ask for a role" page. The application and the role come from the app's link,
 * so the user can change them: they only say what is asked for, and are checked again on the server.
 */
public record RoleRequestForm(

		String application,

		String role,

		@Size(max = 300, message = "Write 300 characters or less.")
		String reason) {

	/** Browsers send a line break as two characters but count it as one in the field's limit. */
	public RoleRequestForm {
		reason = reason == null || reason.isBlank() ? null : reason.strip().replace("\r\n", "\n");
	}

	/** Without the reason: it is the user's personal text. */
	@Override
	public String toString() {
		return "RoleRequestForm[application=" + application + ", role=" + role + "]";
	}
}
