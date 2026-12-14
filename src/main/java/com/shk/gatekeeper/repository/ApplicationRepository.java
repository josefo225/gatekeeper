package com.shk.gatekeeper.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import com.shk.gatekeeper.entity.Application;

public interface ApplicationRepository extends JpaRepository<Application, Long> {

	Optional<Application> findByCode(String code);

	/**
	 * The application an OAuth2 client belongs to, by the client's internal id
	 * ({@code RegisteredClient.getId()}, not its {@code client_id}).
	 */
	@Query(nativeQuery = true, value = """
			SELECT a.* FROM application a
			JOIN application_client ac ON ac.application_id = a.id
			WHERE ac.registered_client_id = :registeredClientId""")
	Optional<Application> findByRegisteredClientId(String registeredClientId);

	/** Links an OAuth2 client (by its internal id) to an application. */
	@Modifying
	@Query(nativeQuery = true, value = """
			INSERT INTO application_client (registered_client_id, application_id)
			VALUES (:registeredClientId, :applicationId)""")
	void addClient(String registeredClientId, Long applicationId);
}
