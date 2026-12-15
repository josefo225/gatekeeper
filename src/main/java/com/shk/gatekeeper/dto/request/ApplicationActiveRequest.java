package com.shk.gatekeeper.dto.request;

import jakarta.validation.constraints.NotNull;

/** Closes ({@code false}) or reopens an application. */
public record ApplicationActiveRequest(@NotNull Boolean active, @NotNull Long version) {
}
