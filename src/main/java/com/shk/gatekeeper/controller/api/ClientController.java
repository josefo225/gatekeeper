package com.shk.gatekeeper.controller.api;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.shk.gatekeeper.dto.request.ClientCreateRequest;
import com.shk.gatekeeper.dto.request.ClientUpdateRequest;
import com.shk.gatekeeper.dto.response.ClientResponse;
import com.shk.gatekeeper.service.ClientService;

import jakarta.validation.Valid;

/** Admin API: an application's OAuth2 clients ({@code ADMIN} only, see SecurityConfig). */
@RestController
@RequestMapping("/api/v1/applications/{code}/clients")
public class ClientController {

	private final ClientService clientService;

	public ClientController(ClientService clientService) {
		this.clientService = clientService;
	}

	/** Not paged: an application has only a few clients. */
	@GetMapping
	public List<ClientResponse> list(@PathVariable String code) {
		return clientService.list(code);
	}

	@GetMapping("/{clientId}")
	public ClientResponse get(@PathVariable String code, @PathVariable String clientId) {
		return clientService.get(code, clientId);
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	public ClientResponse create(@PathVariable String code, @Valid @RequestBody ClientCreateRequest request) {
		return clientService.create(code, request);
	}

	@PutMapping("/{clientId}")
	public ClientResponse update(@PathVariable String code, @PathVariable String clientId,
			@Valid @RequestBody ClientUpdateRequest request) {
		return clientService.update(code, clientId, request);
	}

	/** Final: Spring's client table can't keep an inactive client. */
	@DeleteMapping("/{clientId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void delete(@PathVariable String code, @PathVariable String clientId) {
		clientService.delete(code, clientId);
	}
}
