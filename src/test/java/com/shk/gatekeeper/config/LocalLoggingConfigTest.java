package com.shk.gatekeeper.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import jakarta.servlet.FilterChain;

class LocalLoggingConfigTest {

	private final LocalLoggingConfig.RequestBodyLoggingFilter filter = new LocalLoggingConfig().requestBodyLoggingFilter();
	private final Logger logger = (Logger) LoggerFactory.getLogger(LocalLoggingConfig.RequestBodyLoggingFilter.class);
	private final ListAppender<ILoggingEvent> appender = new ListAppender<>();
	private Level previousLevel;

	@BeforeEach
	void captureLogs() {
		previousLevel = logger.getLevel();
		logger.setLevel(Level.DEBUG);
		appender.start();
		logger.addAppender(appender);
	}

	@AfterEach
	void stopCapturingLogs() {
		logger.detachAppender(appender);
		logger.setLevel(previousLevel);
	}

	@ParameterizedTest
	@ValueSource(strings = {"/login", "/signup", "/oauth2/token", "/oauth2/authorize", "/api/v1/me/password",
			"/reset-Password", "/connect/logout", "/userinfo"})
	void sensitivePaths(String path) {
		assertThat(LocalLoggingConfig.isSensitive(path)).isTrue();
	}

	@ParameterizedTest
	@ValueSource(strings = {"/api/v1/users", "/api/v1/me", "/.well-known/openid-configuration"})
	void otherPathsAreNotSensitive(String path) {
		assertThat(LocalLoggingConfig.isSensitive(path)).isFalse();
	}

	@Test
	void logsBodyOfNormalRequest() throws Exception {
		filter.doFilter(request("/api/v1/me", "{\"name\":\"Ann\"}"), new MockHttpServletResponse(), readBody());

		assertThat(messages()).anySatisfy(message -> assertThat(message).contains("{\"name\":\"Ann\"}"));
	}

	@Test
	void neverLogsSensitiveRequest() throws Exception {
		filter.doFilter(request("/login", "username=ann&password=secret-password"), new MockHttpServletResponse(),
				readBody());

		assertThat(messages()).isEmpty();
	}

	private List<String> messages() {
		return appender.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
	}

	/** The body is only captured when the request reads it, as a controller would. */
	private static FilterChain readBody() {
		return (req, res) -> req.getInputStream().readAllBytes();
	}

	private static MockHttpServletRequest request(String uri, String body) {
		MockHttpServletRequest request = new MockHttpServletRequest("POST", uri);
		request.setContent(body.getBytes(StandardCharsets.UTF_8));
		return request;
	}
}
