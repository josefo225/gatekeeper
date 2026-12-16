package com.shk.gatekeeper.controller.page;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * The login page. Spring Security handles the form's POST to {@code /login} (password check,
 * session, going back to the page the user came from).
 */
@Controller
public class LoginController {

	@GetMapping("/login")
	String login() {
		return "login";
	}
}
