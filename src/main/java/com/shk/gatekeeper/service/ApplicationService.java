package com.shk.gatekeeper.service;

import java.util.Map;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.shk.gatekeeper.config.CurrentUser;
import com.shk.gatekeeper.dto.request.ApplicationActiveRequest;
import com.shk.gatekeeper.dto.request.ApplicationCreateRequest;
import com.shk.gatekeeper.dto.request.ApplicationRolesRequest;
import com.shk.gatekeeper.dto.request.ApplicationUpdateRequest;
import com.shk.gatekeeper.dto.response.ApplicationResponse;
import com.shk.gatekeeper.entity.Application;
import com.shk.gatekeeper.exception.BusinessRuleException;
import com.shk.gatekeeper.exception.ResourceNotFoundException;
import com.shk.gatekeeper.mapper.ApplicationMapper;
import com.shk.gatekeeper.repository.ApplicationRepository;

/**
 * The admin API's applications: list, create, rename, set how users get roles, close and reopen. An application's
 * {@code code} never changes (apps check it as the tokens' {@code aud}). Closing an application
 * stops its clients from getting tokens ({@link AccessService}); its grants are kept.
 */
@Service
@Transactional(readOnly = true)
public class ApplicationService {

	private static final Logger log = LoggerFactory.getLogger(ApplicationService.class);

	private final ApplicationRepository applicationRepository;
	private final ApplicationMapper applicationMapper;
	private final CurrentUser currentUser;

	public ApplicationService(ApplicationRepository applicationRepository, ApplicationMapper applicationMapper,
			CurrentUser currentUser) {
		this.applicationRepository = applicationRepository;
		this.applicationMapper = applicationMapper;
		this.currentUser = currentUser;
	}

	/** Applications matching the filters (see {@link ApplicationRepository#search}); a blank name is ignored. */
	public Page<ApplicationResponse> search(String name, Boolean active, Pageable pageable) {
		String nameFilter = name == null || name.isBlank() ? null : name.strip();
		return applicationRepository.search(nameFilter, active, pageable).map(applicationMapper::toResponse);
	}

	public ApplicationResponse get(String code) {
		return applicationMapper.toResponse(find(code));
	}

	@Transactional
	public ApplicationResponse create(ApplicationCreateRequest request) {
		if (applicationRepository.existsByCode(request.code())) {
			throw new BusinessRuleException("application.codeTaken", "An application with code " + request.code()
					+ " already exists", Map.of("code", request.code()));
		}
		Application application = applicationMapper.toEntity(request);
		applicationRepository.saveAndFlush(application);
		log.info("Application created: code={}, by={}", application.getCode(), actor());
		return applicationMapper.toResponse(application);
	}

	@Transactional
	public ApplicationResponse update(String code, ApplicationUpdateRequest request) {
		Application application = find(code);
		checkVersion(application, request.version());
		applicationMapper.update(request, application);
		applicationRepository.saveAndFlush(application);
		log.info("Application updated: code={}, by={}", code, actor());
		return applicationMapper.toResponse(application);
	}

	/**
	 * Replaces how users get roles in an application: its default role, the automatic access and
	 * the roles users may ask for ({@link AccessService} and {@link RoleRequestService} apply
	 * them). Never for {@code gatekeeper}: its roles protect every application, so a mistake here
	 * could make every new user an admin.
	 */
	@Transactional
	public ApplicationResponse updateRoles(String code, ApplicationRolesRequest request) {
		Application application = find(code);
		checkVersion(application, request.version());
		if (AccessService.GATEKEEPER_APPLICATION.equals(code)) {
			throw new BusinessRuleException("application.gatekeeperRoles",
					"The gatekeeper application's roles are only granted by an admin.", Map.of());
		}
		if (request.automaticAccess() && request.defaultRole() == null) {
			throw new BusinessRuleException("application.defaultRoleRequired",
					"Automatic access needs a default role.", Map.of());
		}
		application.setDefaultRole(request.defaultRole());
		application.setAutomaticAccess(request.automaticAccess());
		application.setRequestableRoles(AccessService.normalizeRoles(request.requestableRoles()));
		applicationRepository.saveAndFlush(application);
		log.info("Application roles changed: code={}, defaultRole={}, automaticAccess={}, requestableRoles={}, by={}", code,
				application.getDefaultRole(), application.isAutomaticAccess(), application.getRequestableRoles(), actor());
		return applicationMapper.toResponse(application);
	}

	/** Closes or reopens an application. {@code gatekeeper} can't be closed: nobody could manage it. */
	@Transactional
	public ApplicationResponse setActive(String code, ApplicationActiveRequest request) {
		Application application = find(code);
		checkVersion(application, request.version());
		if (!request.active() && AccessService.GATEKEEPER_APPLICATION.equals(code)) {
			throw new BusinessRuleException("application.gatekeeperRequired",
					"The gatekeeper application can't be closed.", Map.of());
		}
		if (application.isActive() != request.active()) {
			application.setActive(request.active());
			applicationRepository.saveAndFlush(application);
			log.info("Application {}: code={}, by={}", request.active() ? "reopened" : "closed", code, actor());
		}
		return applicationMapper.toResponse(application);
	}

	private Application find(String code) {
		return applicationRepository.findByCode(code).orElseThrow(() -> new ResourceNotFoundException("Application", code));
	}

	private static void checkVersion(Application application, long version) {
		if (application.getVersion() != version) {
			throw new ObjectOptimisticLockingFailureException(Application.class, application.getId());
		}
	}

	private String actor() {
		return currentUser.id().map(UUID::toString).orElse("system");
	}
}
