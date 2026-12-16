package com.shk.gatekeeper.controller.page;

import java.security.Principal;
import java.util.UUID;

import org.springframework.security.web.savedrequest.HttpSessionRequestCache;
import org.springframework.security.web.savedrequest.RequestCache;
import org.springframework.security.web.savedrequest.SavedRequest;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;

import com.shk.gatekeeper.config.PasswordChangeFilter;
import com.shk.gatekeeper.dto.request.PasswordChangeRequest;
import com.shk.gatekeeper.exception.BusinessRuleException;
import com.shk.gatekeeper.service.UserService;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;

/**
 * The "change password" page of the login flow, for users whose password an admin has reset
 * ({@link PasswordChangeFilter} sends them here). Other users can't use it: voluntary changes
 * are a later feature, with their own rules. After the change the user continues where they
 * were going (e.g. back to the app), or to the home page.
 */
@Controller
public class PasswordChangeController {

	private static final String VIEW = "change-password";
	private static final String FORM = "passwordChangeRequest";

	private final UserService userService;
	private final RequestCache requestCache = new HttpSessionRequestCache();

	public PasswordChangeController(UserService userService) {
		this.userService = userService;
	}

	@GetMapping(PasswordChangeFilter.CHANGE_PASSWORD_PATH)
	String page(Principal principal, Model model) {
		if (!userService.isPasswordChangeRequired(userId(principal))) {
			return "redirect:/";
		}
		model.addAttribute(FORM, PasswordChangeRequest.empty());
		return VIEW;
	}

	@PostMapping(PasswordChangeFilter.CHANGE_PASSWORD_PATH)
	String change(@Valid @ModelAttribute(FORM) PasswordChangeRequest form, BindingResult result, Principal principal,
			HttpServletRequest request, HttpServletResponse response) {
		UUID userId = userId(principal);
		if (!userService.isPasswordChangeRequired(userId)) {
			return "redirect:/";
		}
		if (!result.hasFieldErrors("newPassword") && !form.newPassword().equals(form.confirmation())) {
			result.rejectValue("confirmation", "password.mismatch", "The passwords don't match.");
		}
		if (result.hasErrors()) {
			return VIEW;
		}
		try {
			userService.changePassword(userId, form.currentPassword(), form.newPassword());
		} catch (BusinessRuleException e) {
			String field = "password.currentIncorrect".equals(e.getCode()) ? "currentPassword" : "newPassword";
			result.rejectValue(field, e.getCode(), e.getMessage());
			return VIEW;
		}
		// A new session id after a credential change (the old one may have been seen by someone).
		request.changeSessionId();
		SavedRequest saved = requestCache.getRequest(request, response);
		return "redirect:" + (saved == null ? "/" : saved.getRedirectUrl());
	}

	private static UUID userId(Principal principal) {
		return UUID.fromString(principal.getName());
	}
}
