package com.shk.gatekeeper.entity;

/** What happened to a role request. The same order as the database's enum: the ones waiting first. */
public enum RoleRequestStatus {
	PENDING, APPROVED, REJECTED
}
