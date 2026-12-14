package com.shk.gatekeeper.controller;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * TEMPORARY: where a successful login lands when the user didn't come from an app. Until the
 * "Authorization server" feature, logins only happen here, so this page just confirms it.
 * That feature replaces it (users then always arrive from an app and go back to it).
 */
@Controller
public class HomeController {

	@GetMapping("/")
	String home() {
		return "home";
	}
}
