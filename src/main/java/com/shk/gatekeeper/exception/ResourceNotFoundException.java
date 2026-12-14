package com.shk.gatekeeper.exception;

import java.util.Map;

/**
 * The requested resource does not exist. Maps to 404, with the
 * code {@code <resource>.notFound} (e.g. {@code user.notFound}) and the {@code id}.
 */
public class ResourceNotFoundException extends RuntimeException {

	private final String code;
	private final Map<String, Object> args;

	/**
	 * @param resource entity name, e.g. {@code "User"}
	 */
	public ResourceNotFoundException(String resource, Object id) {
		super(resource + " with id " + id + " was not found");
		this.code = Character.toLowerCase(resource.charAt(0)) + resource.substring(1) + ".notFound";
		this.args = Map.of("id", id);
	}

	public String getCode() {
		return code;
	}

	public Map<String, Object> getArgs() {
		return args;
	}
}
