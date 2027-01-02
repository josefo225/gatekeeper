package com.shk.gatekeeper.dto.request;

import jakarta.validation.constraints.NotNull;

/** Approves ({@code true}) or rejects a role request. */
public record RoleRequestApprovedRequest(@NotNull Boolean approved, @NotNull Long version) {
}
