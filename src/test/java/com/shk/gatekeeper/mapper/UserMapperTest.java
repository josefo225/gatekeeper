package com.shk.gatekeeper.mapper;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.shk.gatekeeper.dto.request.UserCreateRequest;
import com.shk.gatekeeper.dto.request.UserUpdateRequest;
import com.shk.gatekeeper.dto.response.UserAccessResponse;
import com.shk.gatekeeper.dto.response.UserResponse;
import com.shk.gatekeeper.entity.Application;
import com.shk.gatekeeper.entity.User;
import com.shk.gatekeeper.entity.UserAccess;

class UserMapperTest {

	private final UserMapper mapper = new UserMapperImpl();

	@Test
	void mapsTheUserWithTheirGrants() {
		User user = user();

		UserResponse response = mapper.toResponse(user);

		assertThat(response.id()).isEqualTo(user.getId());
		assertThat(response.email()).isEqualTo("ana@example.com");
		assertThat(response.name()).isEqualTo("Ana");
		assertThat(response.active()).isTrue();
		assertThat(response.passwordChangeRequired()).isTrue();
		assertThat(response.version()).isEqualTo(4);
		assertThat(response.access()).hasSize(1);
		UserAccessResponse access = response.access().getFirst();
		assertThat(access.application().code()).isEqualTo("mybudget");
		assertThat(access.application().name()).isEqualTo("My Budget");
		assertThat(access.roles()).containsExactly("USER", "OWNER");
		assertThat(access.version()).isEqualTo(1);
	}

	@Test
	void neverMapsThePasswordHash() {
		UserResponse response = mapper.toResponse(user());

		assertThat(UserResponse.class.getRecordComponents())
				.extracting(component -> component.getName().toLowerCase())
				.noneMatch(name -> name.contains("hash") || name.equals("password"));
		assertThat(response.toString()).doesNotContain("{bcrypt}");
	}

	@Test
	void theRolesAreACopy() {
		UserAccess grant = grant();

		UserAccessResponse response = mapper.toAccessResponse(grant);
		grant.getRoles().add("ADMIN");

		assertThat(response.roles()).containsExactly("USER", "OWNER");
	}

	@Test
	void toEntityCopiesOnlyTheName() {
		User user = mapper.toEntity(new UserCreateRequest("ana@example.com", "Ana", "temporary password"));

		assertThat(user.getName()).isEqualTo("Ana");
		assertThat(user.getId()).isNull();
		assertThat(user.getEmail()).isNull();
		assertThat(user.getPasswordHash()).isNull();
		assertThat(user.isActive()).isTrue();
		assertThat(user.getAccess()).isEmpty();
	}

	@Test
	void updateChangesOnlyTheName() {
		User user = user();
		UUID id = user.getId();

		mapper.update(new UserUpdateRequest("new@example.com", "Ana López", 9L), user);

		assertThat(user.getName()).isEqualTo("Ana López");
		assertThat(user.getId()).isEqualTo(id);
		assertThat(user.getEmail()).isEqualTo("ana@example.com");
		assertThat(user.getPasswordHash()).isEqualTo("{bcrypt}secret-hash");
		assertThat(user.isPasswordChangeRequired()).isTrue();
		assertThat(user.getVersion()).isEqualTo(4);
		assertThat(user.getAccess()).hasSize(1);
	}

	private static User user() {
		User user = new User();
		user.setId(UUID.randomUUID());
		user.setEmail("ana@example.com");
		user.setName("Ana");
		user.setPasswordHash("{bcrypt}secret-hash");
		user.setPasswordChangeRequired(true);
		user.setVersion(4);
		user.getAccess().add(grant());
		return user;
	}

	private static UserAccess grant() {
		Application application = new Application();
		application.setCode("mybudget");
		application.setName("My Budget");
		UserAccess access = new UserAccess();
		access.setApplication(application);
		access.setRoles(new ArrayList<>(List.of("USER", "OWNER")));
		access.setVersion(1);
		return access;
	}
}
