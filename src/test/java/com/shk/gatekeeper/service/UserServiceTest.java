package com.shk.gatekeeper.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;

import com.shk.gatekeeper.dto.request.SignupRequest;
import com.shk.gatekeeper.entity.User;
import com.shk.gatekeeper.repository.UserRepository;

@ExtendWith(MockitoExtension.class)
class UserServiceTest {

	@Mock
	private UserRepository userRepository;

	@Mock
	private PasswordEncoder passwordEncoder;

	@InjectMocks
	private UserService userService;

	@Test
	void signupCreatesAnActiveUserWithLowerCaseEmailAndHashedPassword() {
		when(userRepository.existsByEmail("ana@example.com")).thenReturn(false);
		when(passwordEncoder.encode(" a long password ")).thenReturn("{bcrypt}hash");

		userService.signup(new SignupRequest("  Ana@Example.COM ", " Ana López ", " a long password "));

		ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
		verify(userRepository).save(saved.capture());
		User user = saved.getValue();
		assertThat(user.getId()).isNotNull();
		assertThat(user.getEmail()).isEqualTo("ana@example.com");
		assertThat(user.getName()).isEqualTo("Ana López");
		assertThat(user.getPasswordHash()).isEqualTo("{bcrypt}hash");
		assertThat(user.isActive()).isTrue();
	}

	@Test
	void signupWithAnExistingEmailCreatesNothingAndReportsNothing() {
		when(userRepository.existsByEmail("ana@example.com")).thenReturn(true);

		userService.signup(new SignupRequest("ANA@example.com", "Ana", "a long password"));

		verify(userRepository, never()).save(any());
		// Hashed anyway, so the answer takes as long as a real signup.
		verify(passwordEncoder).encode("a long password");
	}

	@Test
	void loginLookupFindsTheUserByEmailInAnyCaseAndUsesTheIdAsName() {
		User user = user(true);
		when(userRepository.findByEmail("ana@example.com")).thenReturn(Optional.of(user));

		UserDetails details = userService.loadUserByUsername(" Ana@Example.com ");

		assertThat(details.getUsername()).isEqualTo(user.getId().toString());
		assertThat(details.getPassword()).isEqualTo("{bcrypt}hash");
		assertThat(details.isEnabled()).isTrue();
		assertThat(details.getAuthorities()).isEmpty();
	}

	@Test
	void loginLookupReturnsAnInactiveUserAsDisabled() {
		when(userRepository.findByEmail("ana@example.com")).thenReturn(Optional.of(user(false)));

		assertThat(userService.loadUserByUsername("ana@example.com").isEnabled()).isFalse();
	}

	@Test
	void loginLookupOfAnUnknownEmailFails() {
		when(userRepository.findByEmail("nobody@example.com")).thenReturn(Optional.empty());

		assertThatThrownBy(() -> userService.loadUserByUsername("nobody@example.com"))
				.isInstanceOf(UsernameNotFoundException.class)
				.hasMessageNotContaining("nobody@example.com");
	}

	private static User user(boolean active) {
		User user = new User();
		user.setId(UUID.randomUUID());
		user.setEmail("ana@example.com");
		user.setName("Ana");
		user.setPasswordHash("{bcrypt}hash");
		user.setActive(active);
		return user;
	}
}
