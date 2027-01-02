package com.shk.gatekeeper.controller.page;

import java.security.Principal;
import java.util.Optional;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;

import com.shk.gatekeeper.dto.request.RoleRequestForm;
import com.shk.gatekeeper.service.RoleRequestService;
import com.shk.gatekeeper.service.RoleRequestService.RoleOffer;
import com.shk.gatekeeper.service.RoleRequestService.State;

import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;

/**
 * The "ask for a role" page: {@code /request-role?application=tetrapod&role=ORGANIZER}. An app
 * links to it; a user who isn't logged in logs in (or signs up) first and comes back here. The
 * request waits for an admin: nothing in the link or the form can give a role.
 */
@Controller
public class RoleRequestPageController {

	private static final String VIEW = "request-role";
	private static final String FORM = "roleRequestForm";

	private final RoleRequestService roleRequestService;

	public RoleRequestPageController(RoleRequestService roleRequestService) {
		this.roleRequestService = roleRequestService;
	}

	@GetMapping("/request-role")
	String page(@ModelAttribute(FORM) RoleRequestForm form, Principal principal, Model model,
			HttpServletResponse response) {
		return show(roleRequestService.open(userId(principal), form.application(), form.role()), model, response);
	}

	/** An invalid form, or one that can't be sent any more, shows the same page with what applies. */
	@PostMapping("/request-role")
	String ask(@Valid @ModelAttribute(FORM) RoleRequestForm form, BindingResult result, Principal principal, Model model,
			HttpServletResponse response) {
		UUID userId = userId(principal);
		return show(result.hasErrors()
				? roleRequestService.open(userId, form.application(), form.role())
				: roleRequestService.ask(userId, form.application(), form.role(), form.reason()), model, response);
	}

	private static String show(Optional<RoleOffer> offer, Model model, HttpServletResponse response) {
		if (offer.isEmpty()) {
			response.setStatus(HttpStatus.NOT_FOUND.value());
		} else if (offer.get().state() == State.BLOCKED) {
			return "redirect:/access-pending";
		}
		model.addAttribute("offer", offer.orElse(null));
		return VIEW;
	}

	private static UUID userId(Principal principal) {
		return UUID.fromString(principal.getName());
	}
}
