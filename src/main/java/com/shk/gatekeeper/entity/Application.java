package com.shk.gatekeeper.entity;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedBy;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/**
 * A product that uses gatekeeper (e.g. {@code mybudget}). Its {@code code} is the access
 * token's {@code aud} and never changes. Closed applications ({@code active = false}) keep their
 * grants, but their clients get no tokens. Never deleted.
 */
@Entity
@Table(name = "application")
@EntityListeners(AuditingEntityListener.class)
public class Application {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(updatable = false)
	private String code;

	private String name;

	private boolean active = true;

	/** The role of a new user who logs in to the application; {@code null}: an admin grants every access. */
	private String defaultRole;

	/** Whether a new user gets the default role at once, or waits for an admin. */
	private boolean automaticAccess;

	/** The roles users may ask for. Always replaced whole. */
	@JdbcTypeCode(SqlTypes.ARRAY)
	@Column(columnDefinition = "text[]")
	private List<String> requestableRoles = new ArrayList<>();

	@Version
	private long version;

	@CreatedDate
	@Column(updatable = false)
	private Instant createdAt;

	@LastModifiedDate
	private Instant updatedAt;

	@LastModifiedBy
	private String updatedBy;

	public Long getId() {
		return id;
	}

	public String getCode() {
		return code;
	}

	public void setCode(String code) {
		this.code = code;
	}

	public String getName() {
		return name;
	}

	public void setName(String name) {
		this.name = name;
	}

	public boolean isActive() {
		return active;
	}

	public void setActive(boolean active) {
		this.active = active;
	}

	public String getDefaultRole() {
		return defaultRole;
	}

	public void setDefaultRole(String defaultRole) {
		this.defaultRole = defaultRole;
	}

	public boolean isAutomaticAccess() {
		return automaticAccess;
	}

	public void setAutomaticAccess(boolean automaticAccess) {
		this.automaticAccess = automaticAccess;
	}

	public List<String> getRequestableRoles() {
		return requestableRoles;
	}

	public void setRequestableRoles(List<String> requestableRoles) {
		this.requestableRoles = requestableRoles;
	}

	public long getVersion() {
		return version;
	}

	public void setVersion(long version) {
		this.version = version;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}

	public Instant getUpdatedAt() {
		return updatedAt;
	}

	public String getUpdatedBy() {
		return updatedBy;
	}
}
