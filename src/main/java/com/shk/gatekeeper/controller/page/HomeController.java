package com.shk.gatekeeper.controller.page;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * Where a login lands when the user opened gatekeeper directly instead of coming from an app
 * (users coming from an app go back to it). Just confirms the login and offers logout.
 */
@Controller
public class HomeController {

	@GetMapping("/")
	String home() {
		return "home";
	}
}
