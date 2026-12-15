package com.shk.gatekeeper.dto.request;

import java.util.List;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

/** Grants a user access to an application with some role names (duplicates are removed). */
public record UserAccessCreateRequest(
		@NotBlank @Size(max = 50) String applicationCode,
		@NotEmpty @Size(max = 20) List<@NotBlank @Size(max = 50) String> roles) {
}
