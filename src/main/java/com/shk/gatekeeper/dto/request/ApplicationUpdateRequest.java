package com.shk.gatekeeper.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Renames an application (its code never changes). */
public record ApplicationUpdateRequest(@NotBlank @Size(max = 100) String name, @NotNull Long version) {
}
