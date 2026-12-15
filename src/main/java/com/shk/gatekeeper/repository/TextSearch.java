package com.shk.gatekeeper.repository;

import java.util.Locale;

import org.springframework.data.jpa.domain.Specification;

/** The text filter of every list: part of a value, ignoring case and accents. */
final class TextSearch {

	private TextSearch() {
	}

	/**
	 * Part of a text column, ignoring case and accents. {@code unaccent} lives in the
	 * {@code public} schema, which isn't on the connection's search path.
	 */
	static <T> Specification<T> contains(String attribute, String value) {
		return (root, query, cb) -> cb.like(
				cb.function("public.unaccent", String.class, cb.lower(root.get(attribute))),
				cb.function("public.unaccent", String.class, cb.literal(likePattern(value))),
				'\\');
	}

	/** {@code %value%} in lower case, with the user's {@code %}, {@code _} and {@code \} matched literally. */
	static String likePattern(String value) {
		String escaped = value.toLowerCase(Locale.ROOT)
				.replace("\\", "\\\\")
				.replace("%", "\\%")
				.replace("_", "\\_");
		return "%" + escaped + "%";
	}
}
