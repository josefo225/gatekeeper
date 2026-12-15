package com.shk.gatekeeper.service;

import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.shk.gatekeeper.config.CurrentUser;
import com.shk.gatekeeper.dto.request.SignupRequest;
import com.shk.gatekeeper.dto.request.UserActiveRequest;
import com.shk.gatekeeper.dto.response.UserResponse;
import com.shk.gatekeeper.entity.User;
import com.shk.gatekeeper.exception.BusinessRuleException;
import com.shk.gatekeeper.exception.ResourceNotFoundException;
import com.shk.gatekeeper.mapper.UserMapper;
import com.shk.gatekeeper.repository.UserRepository;

/**
 * Users' accounts: signup, the lookup Spring Security uses to check a login, and the admin
 * API's list, details and deactivation (grants: {@link AccessService}).
 */
@Service
@Transactional(readOnly = true)
public class UserService implements UserDetailsService {

	private static final Logger log = LoggerFactory.getLogger(UserService.class);

	private final UserRepository userRepository;
	private final PasswordEncoder passwordEncoder;
	private final UserMapper userMapper;
	private final CurrentUser currentUser;

	public UserService(UserRepository userRepository, PasswordEncoder passwordEncoder, UserMapper userMapper,
			CurrentUser currentUser) {
		this.userRepository = userRepository;
		this.passwordEncoder = passwordEncoder;
		this.userMapper = userMapper;
		this.currentUser = currentUser;
	}

	/** Users matching the filters (see {@link UserRepository#search}); blank text filters are ignored. */
	public Page<UserResponse> search(String name, String email, Boolean active, Boolean hasAccess, Pageable pageable) {
		return userRepository.search(blankToNull(name), blankToNull(email), active, hasAccess, pageable)
				.map(userMapper::toResponse);
	}

	public UserResponse get(UUID id) {
		return userMapper.toResponse(find(id));
	}

	/**
	 * Deactivates (soft delete) or reactivates a user. An inactive user can't log in or get new
	 * tokens; the tokens they already have expire within their lifetime. Admins can't deactivate
	 * themselves (they would lock themselves out, possibly as the last admin).
	 */
	@Transactional
	public UserResponse setActive(UUID id, UserActiveRequest request) {
		User user = find(id);
		if (user.getVersion() != request.version()) {
			throw new ObjectOptimisticLockingFailureException(User.class, id);
		}
		if (!request.active() && currentUser.id().filter(id::equals).isPresent()) {
			throw new BusinessRuleException("user.selfDeactivation", "You can't deactivate your own account.", Map.of());
		}
		if (user.isActive() != request.active()) {
			user.setActive(request.active());
			userRepository.saveAndFlush(user);
			log.info("User {}: id={}, by={}", request.active() ? "reactivated" : "deactivated", id, actor());
		}
		return userMapper.toResponse(user);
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

	private User find(UUID id) {
		return userRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("User", id));
	}

	private String actor() {
		return currentUser.id().map(UUID::toString).orElse("system");
	}

	private static String blankToNull(String value) {
		return value == null || value.isBlank() ? null : value.strip();
	}

	/** Emails are compared ignoring case and surrounding spaces, and stored that way. */
	static String normalizeEmail(String email) {
		return email == null ? "" : email.strip().toLowerCase(Locale.ROOT);
	}
}
