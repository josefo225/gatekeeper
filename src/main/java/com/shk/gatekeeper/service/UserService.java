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
import com.shk.gatekeeper.dto.request.PasswordResetRequest;
import com.shk.gatekeeper.dto.request.SignupRequest;
import com.shk.gatekeeper.dto.request.UserActiveRequest;
import com.shk.gatekeeper.dto.request.UserCreateRequest;
import com.shk.gatekeeper.dto.request.UserUpdateRequest;
import com.shk.gatekeeper.dto.response.UserResponse;
import com.shk.gatekeeper.entity.User;
import com.shk.gatekeeper.exception.BusinessRuleException;
import com.shk.gatekeeper.exception.ResourceNotFoundException;
import com.shk.gatekeeper.mapper.UserMapper;
import com.shk.gatekeeper.repository.UserRepository;

/**
 * Users' accounts: signup, the lookup Spring Security uses to check a login, the forced
 * password change after an admin's reset, and the admin API's list, details, creation, editing,
 * deactivation and password reset (grants: {@link AccessService}).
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
	 * Creates a user with the temporary password the admin chose, which they must change at the
	 * first login, and with no access to any application until it is granted. Unlike signup, it
	 * reports an email that is already taken: only admins get here.
	 */
	@Transactional
	public UserResponse create(UserCreateRequest request) {
		String email = normalizeEmail(request.email());
		checkEmailIsFree(email);
		User user = userMapper.toEntity(request);
		user.setId(UUID.randomUUID());
		user.setEmail(email);
		user.setPasswordHash(passwordEncoder.encode(request.temporaryPassword()));
		user.setPasswordChangeRequired(true);
		// The id is already set, so Spring Data merges: only the returned copy has the audit dates.
		User saved = userRepository.saveAndFlush(user);
		log.info("User created: id={}, by={}", saved.getId(), actor());
		return userMapper.toResponse(saved);
	}

	/** Changes a user's name and email (the login name from then on). Their id never changes. */
	@Transactional
	public UserResponse update(UUID id, UserUpdateRequest request) {
		User user = find(id);
		if (user.getVersion() != request.version()) {
			throw new ObjectOptimisticLockingFailureException(User.class, id);
		}
		String email = normalizeEmail(request.email());
		if (!email.equals(user.getEmail())) {
			checkEmailIsFree(email);
		}
		userMapper.update(request, user);
		user.setEmail(email);
		userRepository.saveAndFlush(user);
		log.info("User updated: id={}, by={}", id, actor());
		return userMapper.toResponse(user);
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
	 * <p>
	 * Inactive users are treated as unknown, not returned as disabled: Spring checks
	 * "disabled" before the password, so their answer would skip the bcrypt time and reveal that
	 * the account exists. For an unknown user Spring runs a dummy bcrypt instead, so every
	 * failed login takes the same time, and shows the same error (no user enumeration).
	 */
	@Override
	public UserDetails loadUserByUsername(String email) {
		User user = userRepository.findByEmail(normalizeEmail(email))
				.orElseThrow(() -> new UsernameNotFoundException("Unknown user"));
		if (!user.isActive()) {
			log.info("Login refused: userId={}, reason=inactive", user.getId());
			throw new UsernameNotFoundException("Unknown user");
		}
		return org.springframework.security.core.userdetails.User.withUsername(user.getId().toString())
				.password(user.getPasswordHash())
				.build();
	}

	private User find(UUID id) {
		return userRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("User", id));
	}

	private void checkEmailIsFree(String email) {
		if (userRepository.existsByEmail(email)) {
			throw new BusinessRuleException("user.emailTaken", "A user with email " + email + " already exists",
					Map.of("email", email));
		}
	}

	private String actor() {
		return currentUser.id().map(UUID::toString).orElse("system");
	}

	private static String blankToNull(String value) {
		return value == null || value.isBlank() ? null : value.strip();
	}

	/** Whether the user must choose a new password before continuing (after an admin's reset). */
	public boolean isPasswordChangeRequired(UUID id) {
		return userRepository.existsByIdAndPasswordChangeRequiredTrue(id);
	}

	/**
	 * The forced change after an admin's reset: checks the current (temporary) password, sets
	 * the new one and clears the flag.
	 *
	 * @throws BusinessRuleException {@code password.currentIncorrect} or {@code password.unchanged}
	 */
	@Transactional
	public void changePassword(UUID id, String currentPassword, String newPassword) {
		User user = find(id);
		if (!passwordEncoder.matches(currentPassword, user.getPasswordHash())) {
			log.info("Password change refused: userId={}, reason=currentIncorrect", id);
			throw new BusinessRuleException("password.currentIncorrect", "The current password is not correct.", Map.of());
		}
		if (passwordEncoder.matches(newPassword, user.getPasswordHash())) {
			throw new BusinessRuleException("password.unchanged",
					"The new password must be different from the current one.", Map.of());
		}
		user.setPasswordHash(passwordEncoder.encode(newPassword));
		user.setPasswordChangeRequired(false);
		userRepository.saveAndFlush(user);
		log.info("Password changed: userId={}", id);
	}

	/**
	 * An admin's reset (how forgotten passwords are handled for now): sets the temporary password
	 * the admin chose and makes the user change it at the next login. Until then the user gets
	 * no tokens, also with a session that was already open.
	 */
	@Transactional
	public UserResponse resetPassword(UUID id, PasswordResetRequest request) {
		User user = find(id);
		if (user.getVersion() != request.version()) {
			throw new ObjectOptimisticLockingFailureException(User.class, id);
		}
		user.setPasswordHash(passwordEncoder.encode(request.temporaryPassword()));
		user.setPasswordChangeRequired(true);
		userRepository.saveAndFlush(user);
		log.info("Password reset: userId={}, by={}", id, actor());
		return userMapper.toResponse(user);
	}

	/** Emails are compared ignoring case and surrounding spaces, and stored that way. */
	static String normalizeEmail(String email) {
		return email == null ? "" : email.strip().toLowerCase(Locale.ROOT);
	}
}
