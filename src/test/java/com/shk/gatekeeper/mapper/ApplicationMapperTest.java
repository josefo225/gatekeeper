package com.shk.gatekeeper.mapper;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.shk.gatekeeper.dto.request.ApplicationCreateRequest;
import com.shk.gatekeeper.dto.request.ApplicationUpdateRequest;
import com.shk.gatekeeper.dto.response.ApplicationResponse;
import com.shk.gatekeeper.entity.Application;

class ApplicationMapperTest {

	private final ApplicationMapper mapper = new ApplicationMapperImpl();

	@Test
	void mapsTheResponse() {
		ApplicationResponse response = mapper.toResponse(application());

		assertThat(response.code()).isEqualTo("mybudget");
		assertThat(response.name()).isEqualTo("My Budget");
		assertThat(response.active()).isFalse();
		assertThat(response.defaultRole()).isEqualTo("USER");
		assertThat(response.automaticAccess()).isTrue();
		assertThat(response.requestableRoles()).containsExactly("OWNER");
		assertThat(response.version()).isEqualTo(4);
		assertThat(mapper.toSummary(application()).code()).isEqualTo("mybudget");
	}

	@Test
	void toEntityCopiesCodeAndNameOnly() {
		Application application = mapper.toEntity(new ApplicationCreateRequest("mybudget", "My Budget"));

		assertThat(application.getCode()).isEqualTo("mybudget");
		assertThat(application.getName()).isEqualTo("My Budget");
		assertThat(application.isActive()).isTrue();
		assertThat(application.getDefaultRole()).isNull();
		assertThat(application.isAutomaticAccess()).isFalse();
		assertThat(application.getRequestableRoles()).isEmpty();
		assertThat(application.getVersion()).isZero();
		assertThat(application.getId()).isNull();
	}

	@Test
	void updateChangesOnlyTheName() {
		Application application = application();

		mapper.update(new ApplicationUpdateRequest("Budget", 99L), application);

		assertThat(application.getName()).isEqualTo("Budget");
		assertThat(application.getCode()).isEqualTo("mybudget");
		assertThat(application.getVersion()).isEqualTo(4);
		assertThat(application.isActive()).isFalse();
		// A rename (the admin UI only sends the name) never clears how users get roles.
		assertThat(application.getDefaultRole()).isEqualTo("USER");
		assertThat(application.isAutomaticAccess()).isTrue();
		assertThat(application.getRequestableRoles()).containsExactly("OWNER");
	}

	private static Application application() {
		Application application = new Application();
		application.setCode("mybudget");
		application.setName("My Budget");
		application.setActive(false);
		application.setDefaultRole("USER");
		application.setAutomaticAccess(true);
		application.setRequestableRoles(List.of("OWNER"));
		application.setVersion(4);
		return application;
	}
}
