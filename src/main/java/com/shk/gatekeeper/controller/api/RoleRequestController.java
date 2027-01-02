package com.shk.gatekeeper.controller.api;

import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PagedModel;
import org.springframework.data.web.SortDefault;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.shk.gatekeeper.dto.request.RoleRequestApprovedRequest;
import com.shk.gatekeeper.dto.response.RoleRequestResponse;
import com.shk.gatekeeper.entity.RoleRequestStatus;
import com.shk.gatekeeper.service.RoleRequestService;

import jakarta.validation.Valid;

/** Admin API: the roles users ask for ({@code ADMIN} only, see SecurityConfig). */
@RestController
@RequestMapping("/api/v1/role-requests")
public class RoleRequestController {

	private final RoleRequestService roleRequestService;

	public RoleRequestController(RoleRequestService roleRequestService) {
		this.roleRequestService = roleRequestService;
	}

	/** By default the ones waiting first, the oldest first. {@code application} is its code. */
	@GetMapping
	public PagedModel<RoleRequestResponse> list(@RequestParam(required = false) RoleRequestStatus status,
			@RequestParam(required = false) String application,
			@SortDefault({ "status", "createdAt" }) Pageable pageable) {
		return new PagedModel<>(roleRequestService.search(status, application, pageable));
	}

	@PatchMapping("/{id}/approved")
	public RoleRequestResponse setApproved(@PathVariable Long id, @Valid @RequestBody RoleRequestApprovedRequest request) {
		return roleRequestService.setApproved(id, request);
	}
}
