package com.shk.gatekeeper.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authentication.event.AuthenticationFailureBadCredentialsEvent;
import org.springframework.security.authentication.event.AuthenticationFailureDisabledEvent;
import org.springframework.security.authentication.event.InteractiveAuthenticationSuccessEvent;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

class AuthenticationEventLoggerTest {

	private static final String EMAIL = "ana@example.com";

	private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
	private final AuthenticationEventLogger eventLogger = new AuthenticationEventLogger(meterRegistry);
	private final Logger logger = (Logger) LoggerFactory.getLogger(AuthenticationEventLogger.class);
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
	void loginSucceededLogsTheUserId() {
		var authenticated = UsernamePasswordAuthenticationToken.authenticated("3f1c-user-id", null, List.of());

		eventLogger.onLoginSucceeded(new InteractiveAuthenticationSuccessEvent(authenticated, getClass()));

		assertThat(messages()).containsExactly("Login succeeded: userId=3f1c-user-id");
		assertThat(attempts("success")).isEqualTo(1);
		assertThat(attempts("failure")).isZero();
	}

	@Test
	void loginFailedLogsTheReasonButNeverTheEmail() {
		var attempt = UsernamePasswordAuthenticationToken.unauthenticated(EMAIL, "a wrong password");

		eventLogger.onLoginFailed(new AuthenticationFailureBadCredentialsEvent(attempt, new BadCredentialsException("x")));
		eventLogger.onLoginFailed(new AuthenticationFailureDisabledEvent(attempt, new DisabledException("x")));

		assertThat(messages()).containsExactly("Login failed: reason=BadCredentialsException",
				"Login failed: reason=DisabledException");
		assertThat(String.join(" ", messages())).doesNotContain(EMAIL).doesNotContain("a wrong password");
		assertThat(attempts("failure")).isEqualTo(2);
		assertThat(attempts("success")).isZero();
	}

	@Test
	void otherFailedAuthenticationsAreNotLoginsAndAreNotLogged() {
		var other = new TestingAuthenticationToken("someone", "secret");

		eventLogger.onLoginFailed(new AuthenticationFailureBadCredentialsEvent(other, new BadCredentialsException("x")));

		assertThat(appender.list).isEmpty();
		assertThat(attempts("failure")).isZero();
	}

	private double attempts(String result) {
		return meterRegistry.get("gatekeeper.login.attempts").tag("result", result).counter().count();
	}

	private List<String> messages() {
		return appender.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
	}
}
