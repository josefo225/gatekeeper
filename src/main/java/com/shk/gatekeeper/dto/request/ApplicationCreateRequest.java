package com.shk.gatekeeper.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * A new application. The {@code code} is the tokens' {@code aud} and never changes: lower case
 * letters, digits and {@code -}, starting with a letter.
 */
public record ApplicationCreateRequest(
		@NotBlank @Pattern(regexp = "[a-z][a-z0-9-]{1,49}") String code,
		@NotBlank @Size(max = 100) String name) {
}
