package com.shk.gatekeeper.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import jakarta.servlet.FilterChain;

class RequestLoggingFilterTest {

	private final RequestLoggingFilter filter = new RequestLoggingFilter();
	private final Logger logger = (Logger) LoggerFactory.getLogger(RequestLoggingFilter.class);
	private final ListAppender<ILoggingEvent> appender = new ListAppender<>();

	@BeforeEach
	void captureLogs() {
		appender.start();
		logger.addAppender(appender);
	}

	@AfterEach
	void stopCapturingLogs() {
		logger.detachAppender(appender);
	}

	@Test
	void usesValidClientRequestId() throws Exception {
		MockHttpServletRequest request = request("GET", "/api/v1/users");
		request.addHeader("X-Request-Id", "abc-123_x.y");
		MockHttpServletResponse response = new MockHttpServletResponse();

		filter.doFilter(request, response, new MockFilterChain());

		assertThat(response.getHeader("X-Request-Id")).isEqualTo("abc-123_x.y");
	}

	@Test
	void generatesRequestIdWhenMissing() throws Exception {
		MockHttpServletResponse response = new MockHttpServletResponse();

		filter.doFilter(request("GET", "/api/v1/users"), response, new MockFilterChain());

		assertThat(UUID.fromString(response.getHeader("X-Request-Id"))).isNotNull();
	}

	@Test
	void replacesInvalidClientRequestId() throws Exception {
		MockHttpServletRequest request = request("GET", "/api/v1/users");
		request.addHeader("X-Request-Id", "bad id\nfake log line");
		MockHttpServletResponse response = new MockHttpServletResponse();

		filter.doFilter(request, response, new MockFilterChain());

		assertThat(UUID.fromString(response.getHeader("X-Request-Id"))).isNotNull();
	}

	@Test
	void replacesTooLongClientRequestId() throws Exception {
		MockHttpServletRequest request = request("GET", "/api/v1/users");
		request.addHeader("X-Request-Id", "a".repeat(65));
		MockHttpServletResponse response = new MockHttpServletResponse();

		filter.doFilter(request, response, new MockFilterChain());

		assertThat(UUID.fromString(response.getHeader("X-Request-Id"))).isNotNull();
	}

	@Test
	void requestIdIsInMdcDuringRequestAndRemovedAfter() throws Exception {
		MockHttpServletRequest request = request("GET", "/api/v1/users");
		request.addHeader("X-Request-Id", "req-1");
		AtomicReference<String> seen = new AtomicReference<>();
		FilterChain chain = (req, res) -> seen.set(MDC.get("requestId"));

		filter.doFilter(request, new MockHttpServletResponse(), chain);

		assertThat(seen.get()).isEqualTo("req-1");
		assertThat(MDC.get("requestId")).isNull();
	}

	@Test
	void logsOneAccessLineWithoutQueryString() throws Exception {
		MockHttpServletRequest request = request("GET", "/api/v1/users");
		request.setQueryString("name=private");
		MockHttpServletResponse response = new MockHttpServletResponse();

		filter.doFilter(request, response, new MockFilterChain());

		assertThat(messages()).singleElement().satisfies(message -> {
			assertThat(message).matches("GET /api/v1/users -> 200 \\(\\d+ ms\\)");
			assertThat(message).doesNotContain("private");
		});
	}

	@Test
	void accessLineIncludesErrorCode() throws Exception {
		MockHttpServletRequest request = request("POST", "/api/v1/users");
		FilterChain chain = (req, res) -> {
			((MockHttpServletResponse) res).setStatus(422);
			req.setAttribute(RequestLoggingFilter.ERROR_CODE_ATTRIBUTE, "application.unknown");
		};

		filter.doFilter(request, new MockHttpServletResponse(), chain);

		assertThat(messages()).singleElement().asString()
				.matches("POST /api/v1/users -> 422 application.unknown \\(\\d+ ms\\)");
	}

	@Test
	void exceptionFromChainIsLoggedAs500AndMdcCleared() {
		FilterChain chain = (req, res) -> {
			throw new IllegalStateException("boom");
		};

		assertThatThrownBy(() -> filter.doFilter(request("GET", "/api/v1/users"), new MockHttpServletResponse(), chain))
				.isInstanceOf(IllegalStateException.class);

		assertThat(messages()).singleElement().asString().startsWith("GET /api/v1/users -> 500 ");
		assertThat(MDC.get("requestId")).isNull();
	}

	private List<String> messages() {
		return appender.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
	}

	private static MockHttpServletRequest request(String method, String uri) {
		return new MockHttpServletRequest(method, uri);
	}
}
