package com.shk.gatekeeper.mapper;

import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingTarget;

import com.shk.gatekeeper.dto.request.ApplicationCreateRequest;
import com.shk.gatekeeper.dto.request.ApplicationUpdateRequest;
import com.shk.gatekeeper.dto.response.ApplicationResponse;
import com.shk.gatekeeper.dto.response.ApplicationSummaryResponse;
import com.shk.gatekeeper.entity.Application;

/** Applications to and from the API. */
@Mapper
public interface ApplicationMapper {

	ApplicationResponse toResponse(Application application);

	ApplicationSummaryResponse toSummary(Application application);

	@Mapping(target = "active", ignore = true)
	@Mapping(target = "defaultRole", ignore = true)
	@Mapping(target = "automaticAccess", ignore = true)
	@Mapping(target = "requestableRoles", ignore = true)
	@Mapping(target = "version", ignore = true)
	Application toEntity(ApplicationCreateRequest request);

	/** Only the name: the code never changes, and the roles have their own request. */
	@Mapping(target = "code", ignore = true)
	@Mapping(target = "active", ignore = true)
	@Mapping(target = "defaultRole", ignore = true)
	@Mapping(target = "automaticAccess", ignore = true)
	@Mapping(target = "requestableRoles", ignore = true)
	@Mapping(target = "version", ignore = true)
	void update(ApplicationUpdateRequest request, @MappingTarget Application application);
}
