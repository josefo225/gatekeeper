package com.shk.gatekeeper.repository;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** The searches run against PostgreSQL (checked with the running app); here only the pattern. */
class TextSearchTest {

	@Test
	void likePatternIsLowerCaseAndMatchesPartOfTheValue() {
		assertThat(TextSearch.likePattern("Ana")).isEqualTo("%ana%");
	}

	@Test
	void likePatternMatchesWildcardsLiterally() {
		assertThat(TextSearch.likePattern("50%_a\\b")).isEqualTo("%50\\%\\_a\\\\b%");
	}
}
