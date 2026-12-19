package com.shk.gatekeeper.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;

import com.shk.gatekeeper.config.CurrentUser;
import com.shk.gatekeeper.dto.request.PasswordResetRequest;
import com.shk.gatekeeper.dto.request.SignupRequest;
import com.shk.gatekeeper.dto.request.UserActiveRequest;
import com.shk.gatekeeper.dto.request.UserCreateRequest;
import com.shk.gatekeeper.dto.request.UserUpdateRequest;
import com.shk.gatekeeper.dto.response.UserResponse;
import com.shk.gatekeeper.exception.BusinessRuleException;
import com.shk.gatekeeper.exception.ResourceNotFoundException;
import com.shk.gatekeeper.mapper.UserMapper;
import com.shk.gatekeeper.entity.User;
import com.shk.gatekeeper.repository.UserRepository;

@ExtendWith(MockitoExtension.class)
class UserServiceTest {

	@Mock
	private UserRepository userRepository;

	@Mock
	private PasswordEncoder passwordEncoder;

	@Mock
	private UserMapper userMapper;

	@Mock
	private CurrentUser currentUser;

	@InjectMocks
	private UserService userService;

	private final UUID adminId = UUID.randomUUID();
	private final UUID userId = UUID.randomUUID();
	private final UserResponse response = new UserResponse(null, null, null, true, false, 0, null, null, null, List.of());

	@BeforeEach
	void actingAdmin() {
		lenient().when(currentUser.id()).thenReturn(Optional.of(adminId));
	}

	// --- Admin API ---

	@Test
	void searchPassesTheFiltersWithBlankTextIgnored() {
		Pageable pageable = PageRequest.of(0, 20);
		User user = new User();
		when(userRepository.search("ana", null, true, false, pageable)).thenReturn(new PageImpl<>(List.of(user)));
		when(userMapper.toResponse(user)).thenReturn(response);

		Page<UserResponse> page = userService.search(" ana ", "  ", true, false, pageable);

		assertThat(page.getContent()).containsExactly(response);
	}

	@Test
	void searchWithNoMatchIsEmpty() {
		Pageable pageable = PageRequest.of(0, 20);
		when(userRepository.search(null, null, null, null, pageable)).thenReturn(Page.empty());

		assertThat(userService.search(null, null, null, null, pageable)).isEmpty();
	}

	@Test
	void getReturnsTheUserOr404() {
		User user = account(true, 0);
		when(userRepository.findById(userId)).thenReturn(Optional.of(user));
		when(userMapper.toResponse(user)).thenReturn(response);
		assertThat(userService.get(userId)).isSameAs(response);

		UUID unknown = UUID.randomUUID();
		when(userRepository.findById(unknown)).thenReturn(Optional.empty());
		assertThatThrownBy(() -> userService.get(unknown))
				.isInstanceOf(ResourceNotFoundException.class)
				.hasFieldOrPropertyWithValue("code", "user.notFound");
	}

	@Test
	void createSavesTheUserWithATemporaryPasswordAndReturnsTheSavedCopy() {
		UserCreateRequest request = new UserCreateRequest("Ana@Example.COM", "Ana", "temporary password");
		User saved = account(true, 0);
		when(userRepository.existsByEmail("ana@example.com")).thenReturn(false);
		when(userMapper.toEntity(request)).thenReturn(new User());
		when(passwordEncoder.encode("temporary password")).thenReturn("{bcrypt}temporary");
		when(userRepository.saveAndFlush(any())).thenReturn(saved);
		when(userMapper.toResponse(saved)).thenReturn(response);

		assertThat(userService.create(request)).isSameAs(response);

		ArgumentCaptor<User> created = ArgumentCaptor.forClass(User.class);
		verify(userRepository).saveAndFlush(created.capture());
		User user = created.getValue();
		assertThat(user.getId()).isNotNull();
		assertThat(user.getEmail()).isEqualTo("ana@example.com");
		assertThat(user.getPasswordHash()).isEqualTo("{bcrypt}temporary");
		assertThat(user.isPasswordChangeRequired()).isTrue();
		assertThat(user.isActive()).isTrue();
	}

	@Test
	void createWithATakenEmailInAnyCaseSavesNothing() {
		when(userRepository.existsByEmail("ana@example.com")).thenReturn(true);

		assertThatThrownBy(() -> userService.create(new UserCreateRequest("ANA@example.com", "Ana", "temporary password")))
				.isInstanceOf(BusinessRuleException.class)
				.hasFieldOrPropertyWithValue("code", "user.emailTaken");
		verify(userRepository, never()).saveAndFlush(any());
	}

	@Test
	void updateChangesTheNameAndTheEmail() {
		User user = account(true, 2);
		user.setEmail("ana@example.com");
		UserUpdateRequest request = new UserUpdateRequest("New@Example.com", "Ana López", 2L);
		when(userRepository.findById(userId)).thenReturn(Optional.of(user));
		when(userRepository.existsByEmail("new@example.com")).thenReturn(false);
		when(userMapper.toResponse(user)).thenReturn(response);

		assertThat(userService.update(userId, request)).isSameAs(response);

		assertThat(user.getEmail()).isEqualTo("new@example.com");
		verify(userMapper).update(request, user);
		verify(userRepository).saveAndFlush(user);
	}

	@Test
	void updateWithTheUsersOwnEmailInAnotherCaseIsNotTaken() {
		User user = account(true, 2);
		user.setEmail("ana@example.com");
		when(userRepository.findById(userId)).thenReturn(Optional.of(user));

		userService.update(userId, new UserUpdateRequest("ANA@example.com", "Ana López", 2L));

		assertThat(user.getEmail()).isEqualTo("ana@example.com");
		verify(userRepository, never()).existsByEmail(any());
		verify(userRepository).saveAndFlush(user);
	}

	@Test
	void updateWithATakenEmailSavesNothing() {
		User user = account(true, 2);
		user.setEmail("ana@example.com");
		when(userRepository.findById(userId)).thenReturn(Optional.of(user));
		when(userRepository.existsByEmail("bob@example.com")).thenReturn(true);

		assertThatThrownBy(() -> userService.update(userId, new UserUpdateRequest("bob@example.com", "Ana", 2L)))
				.isInstanceOf(BusinessRuleException.class)
				.hasFieldOrPropertyWithValue("code", "user.emailTaken");
		assertThat(user.getEmail()).isEqualTo("ana@example.com");
		verify(userRepository, never()).saveAndFlush(any());
	}

	@Test
	void updateWithAStaleVersionIs409AndSavesNothing() {
		when(userRepository.findById(userId)).thenReturn(Optional.of(account(true, 2)));

		assertThatThrownBy(() -> userService.update(userId, new UserUpdateRequest("ana@example.com", "Ana", 1L)))
				.isInstanceOf(ObjectOptimisticLockingFailureException.class);
		verify(userRepository, never()).saveAndFlush(any());
	}

	@Test
	void updateOfAnUnknownUserIs404() {
		when(userRepository.findById(userId)).thenReturn(Optional.empty());

		assertThatThrownBy(() -> userService.update(userId, new UserUpdateRequest("ana@example.com", "Ana", 0L)))
				.isInstanceOf(ResourceNotFoundException.class);
	}

	@Test
	void setActiveDeactivatesTheUser() {
		User user = account(true, 2);
		when(userRepository.findById(userId)).thenReturn(Optional.of(user));
		when(userMapper.toResponse(user)).thenReturn(response);

		assertThat(userService.setActive(userId, new UserActiveRequest(false, 2L))).isSameAs(response);

		assertThat(user.isActive()).isFalse();
		verify(userRepository).saveAndFlush(user);
	}

	@Test
	void setActiveToTheCurrentValueSavesNothing() {
		User user = account(true, 2);
		when(userRepository.findById(userId)).thenReturn(Optional.of(user));

		userService.setActive(userId, new UserActiveRequest(true, 2L));

		verify(userRepository, never()).saveAndFlush(any());
	}

	@Test
	void setActiveWithAStaleVersionIs409AndSavesNothing() {
		User user = account(true, 2);
		when(userRepository.findById(userId)).thenReturn(Optional.of(user));

		assertThatThrownBy(() -> userService.setActive(userId, new UserActiveRequest(false, 1L)))
				.isInstanceOf(ObjectOptimisticLockingFailureException.class);
		assertThat(user.isActive()).isTrue();
		verify(userRepository, never()).saveAndFlush(any());
	}

	@Test
	void anAdminCantDeactivateThemselves() {
		User admin = account(true, 0);
		admin.setId(adminId);
		when(userRepository.findById(adminId)).thenReturn(Optional.of(admin));

		assertThatThrownBy(() -> userService.setActive(adminId, new UserActiveRequest(false, 0L)))
				.isInstanceOf(BusinessRuleException.class)
				.hasFieldOrPropertyWithValue("code", "user.selfDeactivation");
		assertThat(admin.isActive()).isTrue();
		verify(userRepository, never()).saveAndFlush(any());
	}

	@Test
	void setActiveForAnUnknownUserIs404() {
		when(userRepository.findById(userId)).thenReturn(Optional.empty());

		assertThatThrownBy(() -> userService.setActive(userId, new UserActiveRequest(false, 0L)))
				.isInstanceOf(ResourceNotFoundException.class);
	}

	private User account(boolean active, long version) {
		User user = new User();
		user.setId(userId);
		user.setActive(active);
		user.setVersion(version);
		return user;
	}

	// --- Passwords ---

	@Test
	void passwordChangeRequiredComesFromTheRepository() {
		when(userRepository.existsByIdAndPasswordChangeRequiredTrue(userId)).thenReturn(true);

		assertThat(userService.isPasswordChangeRequired(userId)).isTrue();
	}

	@Test
	void changePasswordSetsTheNewHashAndClearsTheFlag() {
		User user = flagged();
		when(passwordEncoder.matches("temporary password", "{bcrypt}temporary")).thenReturn(true);
		when(passwordEncoder.matches("my own new password", "{bcrypt}temporary")).thenReturn(false);
		when(passwordEncoder.encode("my own new password")).thenReturn("{bcrypt}new");

		userService.changePassword(userId, "temporary password", "my own new password");

		assertThat(user.getPasswordHash()).isEqualTo("{bcrypt}new");
		assertThat(user.isPasswordChangeRequired()).isFalse();
		verify(userRepository).saveAndFlush(user);
	}

	@Test
	void changePasswordWithAWrongCurrentPasswordSavesNothing() {
		User user = flagged();
		when(passwordEncoder.matches("wrong password!", "{bcrypt}temporary")).thenReturn(false);

		assertThatThrownBy(() -> userService.changePassword(userId, "wrong password!", "my own new password"))
				.isInstanceOf(BusinessRuleException.class)
				.hasFieldOrPropertyWithValue("code", "password.currentIncorrect");
		assertThat(user.isPasswordChangeRequired()).isTrue();
		verify(userRepository, never()).saveAndFlush(any());
	}

	@Test
	void changePasswordToTheSamePasswordSavesNothing() {
		flagged();
		when(passwordEncoder.matches("temporary password", "{bcrypt}temporary")).thenReturn(true);

		assertThatThrownBy(() -> userService.changePassword(userId, "temporary password", "temporary password"))
				.isInstanceOf(BusinessRuleException.class)
				.hasFieldOrPropertyWithValue("code", "password.unchanged");
		verify(userRepository, never()).saveAndFlush(any());
	}

	@Test
	void resetPasswordSetsTheTemporaryHashAndTheFlag() {
		User user = account(true, 2);
		user.setPasswordHash("{bcrypt}old");
		when(userRepository.findById(userId)).thenReturn(Optional.of(user));
		when(passwordEncoder.encode("temporary password")).thenReturn("{bcrypt}temporary");
		when(userMapper.toResponse(user)).thenReturn(response);

		assertThat(userService.resetPassword(userId, new PasswordResetRequest("temporary password", 2L))).isSameAs(response);

		assertThat(user.getPasswordHash()).isEqualTo("{bcrypt}temporary");
		assertThat(user.isPasswordChangeRequired()).isTrue();
		verify(userRepository).saveAndFlush(user);
	}

	@Test
	void resetPasswordWithAStaleVersionIs409AndSavesNothing() {
		User user = account(true, 2);
		when(userRepository.findById(userId)).thenReturn(Optional.of(user));

		assertThatThrownBy(() -> userService.resetPassword(userId, new PasswordResetRequest("temporary password", 1L)))
				.isInstanceOf(ObjectOptimisticLockingFailureException.class);
		assertThat(user.isPasswordChangeRequired()).isFalse();
		verify(passwordEncoder, never()).encode(any());
		verify(userRepository, never()).saveAndFlush(any());
	}

	@Test
	void resetPasswordOfAnUnknownUserIs404() {
		when(userRepository.findById(userId)).thenReturn(Optional.empty());

		assertThatThrownBy(() -> userService.resetPassword(userId, new PasswordResetRequest("temporary password", 0L)))
				.isInstanceOf(ResourceNotFoundException.class);
	}

	private User flagged() {
		User user = account(true, 1);
		user.setPasswordHash("{bcrypt}temporary");
		user.setPasswordChangeRequired(true);
		when(userRepository.findById(userId)).thenReturn(Optional.of(user));
		return user;
	}

	// --- Signup and login ---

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
	void loginLookupTreatsAnInactiveUserAsUnknown() {
		// Like an unknown email, so Spring runs its dummy password check: the same timing.
		when(userRepository.findByEmail("ana@example.com")).thenReturn(Optional.of(user(false)));

		assertThatThrownBy(() -> userService.loadUserByUsername("ana@example.com"))
				.isInstanceOf(UsernameNotFoundException.class)
				.hasMessageNotContaining("ana@example.com");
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
