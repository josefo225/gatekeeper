package com.shk.gatekeeper.dto.request;

import java.util.List;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Replaces the role names of a user's grant (duplicates are removed). */
public record UserAccessUpdateRequest(
		@NotEmpty @Size(max = 20) List<@NotBlank @Size(max = 50) String> roles,
		@NotNull Long version) {
}
