package com.shk.gatekeeper.dto.request;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * The signup form. The messages are shown on the page next to each field. The password is
 * never trimmed: every character counts (NIST 800-63B).
 */
public record SignupRequest(

		@NotBlank(message = "Enter your email.")
		@Email(message = "Enter a valid email.")
		@Size(max = 254, message = "The email can have at most 254 characters.")
		String email,

		@NotBlank(message = "Enter your name.")
		@Size(max = 100, message = "The name can have at most 100 characters.")
		String name,

		@NotNull(message = "Enter a password.")
		@Size(min = 12, max = 128, message = "The password must have between 12 and 128 characters.")
		String password) {

	/** Spaces around the email and name are dropped before validation (never in the password). */
	public SignupRequest {
		email = email == null ? null : email.strip();
		name = name == null ? null : name.strip();
	}

	/** An empty form, for the first time the page is shown. */
	public static SignupRequest empty() {
		return new SignupRequest("", "", "");
	}
}
