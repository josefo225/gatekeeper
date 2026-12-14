package com.shk.gatekeeper.service;

import java.util.Locale;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.shk.gatekeeper.dto.request.SignupRequest;
import com.shk.gatekeeper.entity.User;
import com.shk.gatekeeper.repository.UserRepository;

/**
 * Users' accounts: signup, and the lookup Spring Security uses to check a login.
 */
@Service
@Transactional(readOnly = true)
public class UserService implements UserDetailsService {

	private static final Logger log = LoggerFactory.getLogger(UserService.class);

	private final UserRepository userRepository;
	private final PasswordEncoder passwordEncoder;

	public UserService(UserRepository userRepository, PasswordEncoder passwordEncoder) {
		this.userRepository = userRepository;
		this.passwordEncoder = passwordEncoder;
	}

	/**
	 * Creates an account with no access to any application (an admin grants it later).
	 * <p>
	 * If the email is already taken nothing is created and nothing is reported: the page shows
	 * the same "Account created" message either way, so signup can't be used to find out which
	 * emails have an account. The password is hashed in both cases, so both take the same time.
	 */
	@Transactional
	public void signup(SignupRequest request) {
		String email = normalizeEmail(request.email());
		String passwordHash = passwordEncoder.encode(request.password());
		if (userRepository.existsByEmail(email)) {
			log.info("Signup with an email that already has an account: nothing created");
			return;
		}
		User user = new User();
		user.setId(UUID.randomUUID());
		user.setEmail(email);
		user.setName(request.name());
		user.setPasswordHash(passwordHash);
		userRepository.save(user);
		log.info("User created: id={}", user.getId());
	}

	/**
	 * Spring Security's lookup for the login form, by email (any case). The authenticated
	 * name is the user's <b>id</b>, not the email: it becomes the tokens' {@code sub}.
	 * Inactive users are returned as disabled, so Spring refuses the login.
	 */
	@Override
	public UserDetails loadUserByUsername(String email) {
		User user = userRepository.findByEmail(normalizeEmail(email))
				// Spring shows the same error as for a wrong password (no user enumeration).
				.orElseThrow(() -> new UsernameNotFoundException("Unknown user"));
		return org.springframework.security.core.userdetails.User.withUsername(user.getId().toString())
				.password(user.getPasswordHash())
				.disabled(!user.isActive())
				.build();
	}

	/** Emails are compared ignoring case and surrounding spaces, and stored that way. */
	static String normalizeEmail(String email) {
		return email == null ? "" : email.strip().toLowerCase(Locale.ROOT);
	}
}
