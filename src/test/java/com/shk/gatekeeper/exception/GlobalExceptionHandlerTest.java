package com.shk.gatekeeper.exception;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Map;

import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.MethodParameter;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.core.PropertyReferenceException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.mock.http.MockHttpInputMessage;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.BindingResult;
import org.springframework.validation.FieldError;
import org.springframework.validation.beanvalidation.SpringValidatorAdapter;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.context.request.ServletWebRequest;

import com.shk.gatekeeper.config.RequestLoggingFilter;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import jakarta.validation.Validation;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

class GlobalExceptionHandlerTest {

	private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

	@Test
	void notFoundReturns404WithCodeAndId() {
		ProblemDetail problem = handler.handleNotFound(new ResourceNotFoundException("Application", 42));

		assertThat(problem.getStatus()).isEqualTo(HttpStatus.NOT_FOUND.value());
		assertThat(problem.getDetail()).isEqualTo("Application with id 42 was not found");
		assertThat(problem.getProperties())
				.containsEntry("code", "application.notFound")
				.containsEntry("args", Map.of("id", 42));
	}

	@Test
	void businessRuleReturns422WithCodeAndArgs() {
		ProblemDetail problem = handler.handleBusinessRule(
				new BusinessRuleException("application.unknown", "Unknown application: shop", Map.of("applicationCode", "shop")));

		assertThat(problem.getStatus()).isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT.value());
		assertThat(problem.getDetail()).isEqualTo("Unknown application: shop");
		assertThat(problem.getProperties())
				.containsEntry("code", "application.unknown")
				.containsEntry("args", Map.of("applicationCode", "shop"));
	}

	@Test
	void businessRuleWithoutArgsHasNoArgsProperty() {
		ProblemDetail problem = handler.handleBusinessRule(new BusinessRuleException("some.rule", "Some rule", Map.of()));

		assertThat(problem.getProperties()).containsEntry("code", "some.rule").doesNotContainKey("args");
	}

	@Test
	void missingTokenReturns401WithCode() {
		ProblemDetail problem = handler.handleUnauthenticated(new InsufficientAuthenticationException("no token"));

		assertThat(problem.getStatus()).isEqualTo(HttpStatus.UNAUTHORIZED.value());
		assertThat(problem.getProperties()).containsEntry("code", "auth.unauthenticated");
		// The reason (e.g. which check failed) is not exposed.
		assertThat(problem.getDetail()).doesNotContain("no token");
	}

	@Test
	void missingRoleReturns403WithCode() {
		ProblemDetail problem = handler.handleForbidden(new AccessDeniedException("denied"));

		assertThat(problem.getStatus()).isEqualTo(HttpStatus.FORBIDDEN.value());
		assertThat(problem.getProperties()).containsEntry("code", "auth.forbidden");
	}

	@Test
	void optimisticLockReturns409() {
		ProblemDetail problem = handler.handleOptimisticLock(mock(ObjectOptimisticLockingFailureException.class));

		assertThat(problem.getStatus()).isEqualTo(HttpStatus.CONFLICT.value());
		assertThat(problem.getDetail()).isEqualTo("The resource was modified by another request. Reload it and try again.");
		assertThat(problem.getProperties()).containsEntry("code", "conflict.version");
	}

	@Test
	void dataIntegrityViolationReturns409WithoutDatabaseMessage() {
		ProblemDetail problem = handler.handleDataIntegrity(
				new DataIntegrityViolationException("duplicate key value violates unique constraint"));

		assertThat(problem.getStatus()).isEqualTo(HttpStatus.CONFLICT.value());
		assertThat(problem.getDetail()).isEqualTo("The request conflicts with existing data. Reload it and try again.");
		assertThat(problem.getProperties()).containsEntry("code", "conflict.data");
	}

	@Test
	void invalidSortPropertyReturns400() {
		PropertyReferenceException ex = mock(PropertyReferenceException.class);
		when(ex.getPropertyName()).thenReturn("balance");

		ProblemDetail problem = handler.handleInvalidSort(ex);

		assertThat(problem.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
		assertThat(problem.getDetail()).isEqualTo("Unknown property: balance");
		assertThat(problem.getProperties())
				.containsEntry("code", "request.invalidSort")
				.containsEntry("args", Map.of("property", "balance"));
	}

	@Test
	void unexpectedErrorReturns500WithoutInternalDetails() {
		ProblemDetail problem = handler.handleUnexpected(new IllegalStateException("secret internals"));

		assertThat(problem.getStatus()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR.value());
		assertThat(problem.getDetail()).isEqualTo("An unexpected error occurred.");
		assertThat(problem.getProperties()).containsEntry("code", "server.error");
	}

	@Test
	void springMvcErrorGetsRequestInvalidCode() throws Exception {
		HttpMessageNotReadableException ex = new HttpMessageNotReadableException("Malformed JSON",
				new MockHttpInputMessage(new byte[0]));

		ResponseEntity<Object> response = handler.handleException(ex, webRequest());

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(((ProblemDetail) response.getBody()).getProperties()).containsEntry("code", "request.invalid");
	}

	@Test
	void springMvcErrorWithoutBodyGetsRequestInvalidCode() throws Exception {
		ResponseEntity<Object> response = handler.handleException(
				new HttpRequestMethodNotSupportedException("DELETE"), webRequest());

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED);
		assertThat(((ProblemDetail) response.getBody()).getProperties()).containsEntry("code", "request.invalid");
	}

	@Test
	void validationErrorKeepsFirstErrorOfEachField() {
		BindingResult bindingResult = new BeanPropertyBindingResult(new Object(), "request");
		bindingResult.addError(fieldError("name", "NotBlank", "must not be blank"));
		bindingResult.addError(fieldError("name", "Size", "size must be between 0 and 120"));
		bindingResult.addError(fieldError("version", "NotNull", "must not be null"));

		ProblemDetail problem = validationProblem(bindingResult);

		assertThat(problem.getProperties())
				.containsEntry("code", "request.validation")
				.containsEntry("errors", Map.of(
						"name", Map.of("code", "NotBlank", "message", "must not be blank"),
						"version", Map.of("code", "NotNull", "message", "must not be null")));
	}

	record SizedRequest(@NotBlank String name, @Size(min = 3, max = 3) String applicationCode) {
	}

	@Test
	void validationErrorIncludesConstraintLimitsAsArgs() {
		SizedRequest target = new SizedRequest("Shop", "US");
		BindingResult bindingResult = new BeanPropertyBindingResult(target, "request");
		new SpringValidatorAdapter(Validation.buildDefaultValidatorFactory().getValidator())
				.validate(target, bindingResult);

		ProblemDetail problem = validationProblem(bindingResult);

		@SuppressWarnings("unchecked")
		Map<String, Map<String, Object>> errors = (Map<String, Map<String, Object>>) problem.getProperties().get("errors");
		assertThat(errors).containsOnlyKeys("applicationCode");
		assertThat(errors.get("applicationCode"))
				.containsEntry("code", "Size")
				.containsEntry("args", Map.of("max", 3, "min", 3));
	}

	@Test
	void problemCarriesRequestIdFromMdc() {
		MDC.put("requestId", "req-1");

		ProblemDetail problem = handler.handleNotFound(new ResourceNotFoundException("Application", 42));

		assertThat(problem.getProperties()).containsEntry("requestId", "req-1");
	}

	@Test
	void springMvcErrorCarriesRequestId() throws Exception {
		MDC.put("requestId", "req-1");

		ResponseEntity<Object> response = handler.handleException(
				new HttpRequestMethodNotSupportedException("DELETE"), webRequest());

		assertThat(((ProblemDetail) response.getBody()).getProperties()).containsEntry("requestId", "req-1");
	}

	@Test
	void problemWithoutRequestIdHasNoRequestIdProperty() {
		ProblemDetail problem = handler.handleNotFound(new ResourceNotFoundException("Application", 42));

		assertThat(problem.getProperties()).doesNotContainKey("requestId");
	}

	@Test
	void errorCodeIsLeftForTheAccessLog() {
		MockHttpServletRequest request = new MockHttpServletRequest();
		RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

		handler.handleBusinessRule(new BusinessRuleException("application.unknown", "Unknown application: shop",
				Map.of("applicationCode", "shop")));

		assertThat(request.getAttribute(RequestLoggingFilter.ERROR_CODE_ATTRIBUTE)).isEqualTo("application.unknown");
	}

	@Test
	void validationErrorCodeIsLeftForTheAccessLog() {
		MockHttpServletRequest request = new MockHttpServletRequest();
		RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
		BindingResult bindingResult = new BeanPropertyBindingResult(new Object(), "request");
		bindingResult.addError(fieldError("name", "NotBlank", "must not be blank"));

		validationProblem(bindingResult);

		assertThat(request.getAttribute(RequestLoggingFilter.ERROR_CODE_ATTRIBUTE)).isEqualTo("request.validation");
	}

	@Test
	void dataConflictLogsOnlyTheConstraintName() {
		Logger logger = (Logger) LoggerFactory.getLogger(GlobalExceptionHandler.class);
		ListAppender<ILoggingEvent> appender = new ListAppender<>();
		appender.start();
		logger.addAppender(appender);
		try {
			handler.handleDataIntegrity(new DataIntegrityViolationException("duplicate key",
					new ConstraintViolationException("Key (code)=(shop) already exists", null, "uq_application_code")));
		} finally {
			logger.detachAppender(appender);
		}

		assertThat(appender.list).singleElement().satisfies(event -> {
			assertThat(event.getLevel()).isEqualTo(Level.WARN);
			assertThat(event.getFormattedMessage()).isEqualTo("Data conflict: constraint uq_application_code");
		});
	}

	@AfterEach
	void clearRequestContext() {
		MDC.clear();
		RequestContextHolder.resetRequestAttributes();
	}

	private ProblemDetail validationProblem(BindingResult bindingResult) {
		MethodArgumentNotValidException ex = new MethodArgumentNotValidException(mock(MethodParameter.class), bindingResult);
		ResponseEntity<Object> response = handler.handleMethodArgumentNotValid(ex, new HttpHeaders(),
				HttpStatus.BAD_REQUEST, webRequest());
		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		return (ProblemDetail) response.getBody();
	}

	private static FieldError fieldError(String field, String code, String message) {
		return new FieldError("request", field, null, false, new String[] {code}, null, message);
	}

	private static ServletWebRequest webRequest() {
		return new ServletWebRequest(new MockHttpServletRequest());
	}
}
