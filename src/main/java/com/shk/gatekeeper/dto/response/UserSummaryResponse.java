package com.shk.gatekeeper.dto.response;

import java.util.UUID;

/** A user as embedded in other responses. */
public record UserSummaryResponse(UUID id, String email, String name) {
}
