package com.shk.gatekeeper.mapper;

import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingTarget;

import com.shk.gatekeeper.dto.request.UserCreateRequest;
import com.shk.gatekeeper.dto.request.UserUpdateRequest;
import com.shk.gatekeeper.dto.response.ApplicationSummaryResponse;
import com.shk.gatekeeper.dto.response.UserAccessResponse;
import com.shk.gatekeeper.dto.response.UserResponse;
import com.shk.gatekeeper.entity.Application;
import com.shk.gatekeeper.entity.User;
import com.shk.gatekeeper.entity.UserAccess;

/**
 * Users to and from the API, and their grants to responses. The responses have no field for the
 * password hash, so it can't be copied. The email is set by the service, which normalizes it.
 */
@Mapper
public interface UserMapper {

	UserResponse toResponse(User user);

	UserAccessResponse toAccessResponse(UserAccess access);

	ApplicationSummaryResponse toSummary(Application application);

	/** Only the name: the service sets the id, the email and the password hash. */
	@Mapping(target = "id", ignore = true)
	@Mapping(target = "email", ignore = true)
	@Mapping(target = "passwordHash", ignore = true)
	@Mapping(target = "active", ignore = true)
	@Mapping(target = "passwordChangeRequired", ignore = true)
	@Mapping(target = "version", ignore = true)
	@Mapping(target = "access", ignore = true)
	User toEntity(UserCreateRequest request);

	/** Only the name: the service sets the email. */
	@Mapping(target = "id", ignore = true)
	@Mapping(target = "email", ignore = true)
	@Mapping(target = "passwordHash", ignore = true)
	@Mapping(target = "active", ignore = true)
	@Mapping(target = "passwordChangeRequired", ignore = true)
	@Mapping(target = "version", ignore = true)
	@Mapping(target = "access", ignore = true)
	void update(UserUpdateRequest request, @MappingTarget User user);
}
