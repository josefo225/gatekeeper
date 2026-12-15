package com.shk.gatekeeper.repository;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import com.shk.gatekeeper.entity.Application;

public interface ApplicationRepository extends JpaRepository<Application, Long>, JpaSpecificationExecutor<Application> {

	Optional<Application> findByCode(String code);

	boolean existsByCode(String code);

	/**
	 * Applications matching every given filter (a {@code null} filter is ignored). {@code name}
	 * matches part of the code or the name, ignoring case and accents.
	 */
	default Page<Application> search(String name, Boolean active, Pageable pageable) {
		List<Specification<Application>> filters = new ArrayList<>();
		if (name != null) {
			filters.add(Specification.anyOf(TextSearch.contains("code", name), TextSearch.contains("name", name)));
		}
		if (active != null) {
			filters.add((root, query, cb) -> cb.equal(root.get("active"), active));
		}
		return findAll(Specification.allOf(filters), pageable);
	}

	/**
	 * The application an OAuth2 client belongs to, by the client's internal id
	 * ({@code RegisteredClient.getId()}, not its {@code client_id}).
	 */
	@Query(nativeQuery = true, value = """
			SELECT a.* FROM application a
			JOIN application_client ac ON ac.application_id = a.id
			WHERE ac.registered_client_id = :registeredClientId""")
	Optional<Application> findByRegisteredClientId(String registeredClientId);

	/** The internal ids of an application's OAuth2 clients. */
	@Query(nativeQuery = true, value = "SELECT registered_client_id FROM application_client WHERE application_id = :applicationId")
	List<String> findRegisteredClientIds(Long applicationId);

	/** Links an OAuth2 client (by its internal id) to an application. */
	@Modifying
	@Query(nativeQuery = true, value = """
			INSERT INTO application_client (registered_client_id, application_id)
			VALUES (:registeredClientId, :applicationId)""")
	void addClient(String registeredClientId, Long applicationId);
}
