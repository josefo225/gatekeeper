package com.shk.gatekeeper.controller.api;

import java.util.UUID;

import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PagedModel;
import org.springframework.data.web.SortDefault;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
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

import com.shk.gatekeeper.dto.request.PasswordResetRequest;
import com.shk.gatekeeper.dto.request.UserAccessCreateRequest;
import com.shk.gatekeeper.dto.request.UserAccessUpdateRequest;
import com.shk.gatekeeper.dto.request.UserActiveRequest;
import com.shk.gatekeeper.dto.request.UserCreateRequest;
import com.shk.gatekeeper.dto.request.UserUpdateRequest;
import com.shk.gatekeeper.dto.response.UserAccessResponse;
import com.shk.gatekeeper.dto.response.UserResponse;
import com.shk.gatekeeper.service.AccessService;
import com.shk.gatekeeper.service.UserService;

import jakarta.validation.Valid;

/** Admin API: users and their access to each application ({@code ADMIN} only, see SecurityConfig). */
@RestController
@RequestMapping("/api/v1/users")
public class UserController {

	private final UserService userService;
	private final AccessService accessService;

	public UserController(UserService userService, AccessService accessService) {
		this.userService = userService;
		this.accessService = accessService;
	}

	/** {@code hasAccess=false} lists the users waiting for access. */
	@GetMapping
	public PagedModel<UserResponse> list(@RequestParam(required = false) String name,
			@RequestParam(required = false) String email, @RequestParam(required = false) Boolean active,
			@RequestParam(required = false) Boolean hasAccess, @SortDefault("name") Pageable pageable) {
		return new PagedModel<>(userService.search(name, email, active, hasAccess, pageable));
	}

	@GetMapping("/{id}")
	public UserResponse get(@PathVariable UUID id) {
		return userService.get(id);
	}

	/** With a temporary password the user must change at the first login; never returned. */
	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	public UserResponse create(@Valid @RequestBody UserCreateRequest request) {
		return userService.create(request);
	}

	@PutMapping("/{id}")
	public UserResponse update(@PathVariable UUID id, @Valid @RequestBody UserUpdateRequest request) {
		return userService.update(id, request);
	}

	@PatchMapping("/{id}/active")
	public UserResponse setActive(@PathVariable UUID id, @Valid @RequestBody UserActiveRequest request) {
		return userService.setActive(id, request);
	}

	/** Sets a temporary password the user must change at the next login; never returned. */
	@PutMapping("/{id}/password")
	public UserResponse resetPassword(@PathVariable UUID id, @Valid @RequestBody PasswordResetRequest request) {
		return userService.resetPassword(id, request);
	}

	@PostMapping("/{id}/access")
	@ResponseStatus(HttpStatus.CREATED)
	public UserAccessResponse grant(@PathVariable UUID id, @Valid @RequestBody UserAccessCreateRequest request) {
		return accessService.grant(id, request);
	}

	@PutMapping("/{id}/access/{applicationCode}")
	public UserAccessResponse changeRoles(@PathVariable UUID id, @PathVariable String applicationCode,
			@Valid @RequestBody UserAccessUpdateRequest request) {
		return accessService.changeRoles(id, applicationCode, request);
	}

	@DeleteMapping("/{id}/access/{applicationCode}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void revoke(@PathVariable UUID id, @PathVariable String applicationCode) {
		accessService.revoke(id, applicationCode);
	}
}
