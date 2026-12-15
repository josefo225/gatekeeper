package com.shk.gatekeeper.repository;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** The search itself runs against PostgreSQL (checked with the running app); here only the pattern. */
class UserRepositoryTest {

	@Test
	void likePatternIsLowerCaseAndMatchesPartOfTheValue() {
		assertThat(UserRepository.likePattern("Ana")).isEqualTo("%ana%");
	}

	@Test
	void likePatternMatchesWildcardsLiterally() {
		assertThat(UserRepository.likePattern("50%_a\\b")).isEqualTo("%50\\%\\_a\\\\b%");
	}
}
