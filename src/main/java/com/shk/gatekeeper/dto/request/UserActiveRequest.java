package com.shk.gatekeeper.dto.request;

import jakarta.validation.constraints.NotNull;

/** Deactivates ({@code false}) or reactivates a user. */
public record UserActiveRequest(@NotNull Boolean active, @NotNull Long version) {
}
