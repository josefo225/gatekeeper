package com.shk.gatekeeper.controller.page;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * The "waiting for access" page: a logged-in user tried to open an app they have no access to
 * yet (no grant, or deactivated). Not an error: an admin has to grant access.
 */
@Controller
public class AccessPendingController {

	@GetMapping("/access-pending")
	String accessPending() {
		return "access-pending";
	}
}
