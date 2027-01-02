package com.shk.gatekeeper.mapper;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.shk.gatekeeper.dto.response.RoleRequestResponse;
import com.shk.gatekeeper.entity.Application;
import com.shk.gatekeeper.entity.RoleRequest;
import com.shk.gatekeeper.entity.RoleRequestStatus;
import com.shk.gatekeeper.entity.User;

class RoleRequestMapperTest {

	@Test
	void mapsTheResponseWithoutThePasswordHash() {
		User user = new User();
		user.setId(UUID.randomUUID());
		user.setEmail("ana@example.com");
		user.setName("Ana");
		user.setPasswordHash("{bcrypt}secret");
		Application application = new Application();
		application.setCode("tetrapod");
		application.setName("Tetrapod");
		RoleRequest request = new RoleRequest();
		request.setUser(user);
		request.setApplication(application);
		request.setRole("ORGANIZER");
		request.setReason("I run a shop");
		request.setStatus(RoleRequestStatus.REJECTED);
		request.setVersion(4);

		RoleRequestResponse response = new RoleRequestMapperImpl().toResponse(request);

		assertThat(response.user().id()).isEqualTo(user.getId());
		assertThat(response.user().email()).isEqualTo("ana@example.com");
		assertThat(response.user().name()).isEqualTo("Ana");
		assertThat(response.application().code()).isEqualTo("tetrapod");
		assertThat(response.role()).isEqualTo("ORGANIZER");
		assertThat(response.reason()).isEqualTo("I run a shop");
		assertThat(response.status()).isEqualTo(RoleRequestStatus.REJECTED);
		assertThat(response.version()).isEqualTo(4);
		assertThat(response.toString()).doesNotContain("secret");
	}
}
