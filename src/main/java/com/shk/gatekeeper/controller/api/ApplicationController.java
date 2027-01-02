package com.shk.gatekeeper.controller.api;

import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PagedModel;
import org.springframework.data.web.SortDefault;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.shk.gatekeeper.dto.request.ApplicationActiveRequest;
import com.shk.gatekeeper.dto.request.ApplicationCreateRequest;
import com.shk.gatekeeper.dto.request.ApplicationRolesRequest;
import com.shk.gatekeeper.dto.request.ApplicationUpdateRequest;
import com.shk.gatekeeper.dto.response.ApplicationResponse;
import com.shk.gatekeeper.service.ApplicationService;

import jakarta.validation.Valid;

/** Admin API: applications, identified by their code ({@code ADMIN} only, see SecurityConfig). */
@RestController
@RequestMapping("/api/v1/applications")
public class ApplicationController {

	private final ApplicationService applicationService;

	public ApplicationController(ApplicationService applicationService) {
		this.applicationService = applicationService;
	}

	@GetMapping
	public PagedModel<ApplicationResponse> list(@RequestParam(required = false) String name,
			@RequestParam(required = false) Boolean active, @SortDefault("code") Pageable pageable) {
		return new PagedModel<>(applicationService.search(name, active, pageable));
	}

	@GetMapping("/{code}")
	public ApplicationResponse get(@PathVariable String code) {
		return applicationService.get(code);
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	public ApplicationResponse create(@Valid @RequestBody ApplicationCreateRequest request) {
		return applicationService.create(request);
	}

	@PutMapping("/{code}")
	public ApplicationResponse update(@PathVariable String code, @Valid @RequestBody ApplicationUpdateRequest request) {
		return applicationService.update(code, request);
	}

	/** The default role, the automatic access and the roles users may ask for. */
	@PutMapping("/{code}/roles")
	public ApplicationResponse updateRoles(@PathVariable String code, @Valid @RequestBody ApplicationRolesRequest request) {
		return applicationService.updateRoles(code, request);
	}

	@PatchMapping("/{code}/active")
	public ApplicationResponse setActive(@PathVariable String code, @Valid @RequestBody ApplicationActiveRequest request) {
		return applicationService.setActive(code, request);
	}
}
