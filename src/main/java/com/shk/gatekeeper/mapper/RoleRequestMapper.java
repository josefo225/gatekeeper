package com.shk.gatekeeper.mapper;

import org.mapstruct.Mapper;

import com.shk.gatekeeper.dto.response.ApplicationSummaryResponse;
import com.shk.gatekeeper.dto.response.RoleRequestResponse;
import com.shk.gatekeeper.dto.response.UserSummaryResponse;
import com.shk.gatekeeper.entity.Application;
import com.shk.gatekeeper.entity.RoleRequest;
import com.shk.gatekeeper.entity.User;

/** Role requests to the API. The user's part has only the id, the email and the name. */
@Mapper
public interface RoleRequestMapper {

	RoleRequestResponse toResponse(RoleRequest request);

	UserSummaryResponse toSummary(User user);

	ApplicationSummaryResponse toSummary(Application application);
}
