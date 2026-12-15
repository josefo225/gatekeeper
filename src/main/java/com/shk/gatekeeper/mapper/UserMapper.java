package com.shk.gatekeeper.mapper;

import org.mapstruct.Mapper;

import com.shk.gatekeeper.dto.response.ApplicationSummaryResponse;
import com.shk.gatekeeper.dto.response.UserAccessResponse;
import com.shk.gatekeeper.dto.response.UserResponse;
import com.shk.gatekeeper.entity.Application;
import com.shk.gatekeeper.entity.User;
import com.shk.gatekeeper.entity.UserAccess;

/**
 * Users and their grants to responses. The responses have no field for the password hash, so
 * it can't be copied. Users are not created or edited through the API yet: no
 * {@code toEntity}/{@code update}.
 */
@Mapper
public interface UserMapper {

	UserResponse toResponse(User user);

	UserAccessResponse toAccessResponse(UserAccess access);

	ApplicationSummaryResponse toSummary(Application application);
}
