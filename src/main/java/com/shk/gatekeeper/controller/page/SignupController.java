package com.shk.gatekeeper.controller.page;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;

import com.shk.gatekeeper.dto.request.SignupRequest;
import com.shk.gatekeeper.service.UserService;

import jakarta.validation.Valid;

/**
 * The signup page. After a valid signup the user goes to the login page; if they started from
 * an app, logging in takes them back to it.
 */
@Controller
public class SignupController {

	private static final String VIEW = "signup";
	private static final String FORM = "signupRequest";

	private final UserService userService;

	public SignupController(UserService userService) {
		this.userService = userService;
	}

	@GetMapping("/signup")
	String signupPage(Model model) {
		model.addAttribute(FORM, SignupRequest.empty());
		return VIEW;
	}

	/** Invalid form: the same page with each error next to its field and the values typed. */
	@PostMapping("/signup")
	String signup(@Valid @ModelAttribute(FORM) SignupRequest request, BindingResult result) {
		if (result.hasErrors()) {
			return VIEW;
		}
		userService.signup(request);
		return "redirect:/login?signup";
	}
}
