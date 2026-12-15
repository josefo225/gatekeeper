package com.shk.gatekeeper.exception;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.hibernate.exception.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.core.PropertyReferenceException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import com.shk.gatekeeper.config.RequestLoggingFilter;

import jakarta.validation.ConstraintViolation;

/**
 * Maps exceptions to RFC 9457 Problem Details.
 * <p>
 * Every response has an English {@code detail} plus a stable {@code code} (and {@code args}
 * when the message has variable parts), so clients can show it in the user's language.
 * All codes are listed in INTEGRATION.md. Every response also carries the {@code requestId}.
 * <p>
 * Logging: the error code goes to the access log line ({@link RequestLoggingFilter}); 409s are
 * logged at WARN and unexpected errors at ERROR, without request data. The whole Problem
 * Details of a 4xx is logged at DEBUG, which is enabled only locally.
 * <p>
 * Extends {@link ResponseEntityExceptionHandler}, so Spring MVC's own exceptions (malformed
 * body, missing parameter, etc.) are also Problem Details; this replaces Spring Boot's default
 * Problem Details handler.
 */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

	private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

	/** Constraint attributes that are not limits the user needs to see. */
	private static final Set<String> NON_ARG_ATTRIBUTES = Set.of("message", "groups", "payload");

	@ExceptionHandler(ResourceNotFoundException.class)
	ProblemDetail handleNotFound(ResourceNotFoundException ex) {
		return problem(HttpStatus.NOT_FOUND, ex.getMessage(), ex.getCode(), ex.getArgs());
	}

	@ExceptionHandler(BusinessRuleException.class)
	ProblemDetail handleBusinessRule(BusinessRuleException ex) {
		return problem(HttpStatus.UNPROCESSABLE_CONTENT, ex.getMessage(), ex.getCode(), ex.getArgs());
	}

	@ExceptionHandler(ObjectOptimisticLockingFailureException.class)
	ProblemDetail handleOptimisticLock(ObjectOptimisticLockingFailureException ex) {
		// The message only names the entity class and its id.
		log.warn("Version conflict: {}", ex.getMessage());
		return problem(HttpStatus.CONFLICT, "The resource was modified by another request. Reload it and try again.",
				"conflict.version", Map.of());
	}

	/**
	 * Safety net for constraint violations (e.g. a unique name) that the service did not catch
	 * first, such as two requests at the same time. The database message is not exposed.
	 */
	@ExceptionHandler(DataIntegrityViolationException.class)
	ProblemDetail handleDataIntegrity(DataIntegrityViolationException ex) {
		// Only the constraint name: the database message can contain the conflicting values.
		log.warn("Data conflict: constraint {}", constraintName(ex));
		return problem(HttpStatus.CONFLICT, "The request conflicts with existing data. Reload it and try again.",
				"conflict.data", Map.of());
	}

	/** A {@code sort} parameter with an unknown property. */
	@ExceptionHandler(PropertyReferenceException.class)
	ProblemDetail handleInvalidSort(PropertyReferenceException ex) {
		return problem(HttpStatus.BAD_REQUEST, "Unknown property: " + ex.getPropertyName(),
				"request.invalidSort", Map.of("property", ex.getPropertyName()));
	}

	/**
	 * The API without a valid access token (missing, malformed, expired, or issued for another
	 * application). Spring Security sends it here (SecurityConfig); the reason is not exposed.
	 */
	@ExceptionHandler(AuthenticationException.class)
	ProblemDetail handleUnauthenticated(AuthenticationException ex) {
		return problem(HttpStatus.UNAUTHORIZED, "A valid access token is required.", "auth.unauthenticated", Map.of());
	}

	/** A valid token without the role the endpoint needs. */
	@ExceptionHandler(AccessDeniedException.class)
	ProblemDetail handleForbidden(AccessDeniedException ex) {
		return problem(HttpStatus.FORBIDDEN, "You do not have permission to do this.", "auth.forbidden", Map.of());
	}

	/** Anything unexpected: logged, and answered without internal details. */
	@ExceptionHandler(Exception.class)
	ProblemDetail handleUnexpected(Exception ex) {
		log.error("Unexpected error", ex);
		return problem(HttpStatus.INTERNAL_SERVER_ERROR, "An unexpected error occurred.", "server.error", Map.of());
	}

	/**
	 * Adds {@code errors}: for each invalid field, its first error as
	 * {@code { code, message, args? }}, e.g. {@code {"code": "Size", "args": {"min": 3, "max": 3}}}.
	 */
	@Override
	protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
			HttpHeaders headers, HttpStatusCode status, WebRequest request) {
		Map<String, Map<String, Object>> errors = new LinkedHashMap<>();
		ex.getBindingResult().getFieldErrors()
				.forEach(error -> errors.putIfAbsent(error.getField(), fieldError(error)));
		ex.getBody().setProperty("code", "request.validation");
		ex.getBody().setProperty("errors", errors);
		return super.handleMethodArgumentNotValid(ex, headers, status, request);
	}

	/**
	 * Gives Spring MVC's own errors (malformed JSON, wrong parameter type, method not allowed,
	 * unknown path, etc.) a code. Some of them arrive without a body; their Problem Details is
	 * then taken from the exception.
	 */
	@Override
	protected ResponseEntity<Object> handleExceptionInternal(Exception ex, Object body, HttpHeaders headers,
			HttpStatusCode statusCode, WebRequest request) {
		if (body == null && ex instanceof ErrorResponse errorResponse) {
			body = errorResponse.getBody();
		}
		if (body instanceof ProblemDetail problem
				&& (problem.getProperties() == null || !problem.getProperties().containsKey("code"))) {
			problem.setProperty("code", statusCode.is5xxServerError() ? "server.error" : "request.invalid");
		}
		if (body instanceof ProblemDetail problem) {
			addRequestInfo(problem);
		}
		return super.handleExceptionInternal(ex, body, headers, statusCode, request);
	}

	private static Map<String, Object> fieldError(FieldError error) {
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("code", error.getCode());
		result.put("message", error.getDefaultMessage());
		Map<String, Object> args = constraintArgs(error);
		if (!args.isEmpty()) {
			result.put("args", args);
		}
		return result;
	}

	/** The constraint's limits (e.g. {@code min}, {@code max}), when it comes from Bean Validation. */
	private static Map<String, Object> constraintArgs(FieldError error) {
		Map<String, Object> args = new TreeMap<>();
		if (error.contains(ConstraintViolation.class)) {
			ConstraintViolation<?> violation = error.unwrap(ConstraintViolation.class);
			violation.getConstraintDescriptor().getAttributes()
					.forEach((name, value) -> {
						if (!NON_ARG_ATTRIBUTES.contains(name)) {
							args.put(name, value);
						}
					});
		}
		return args;
	}

	private static ProblemDetail problem(HttpStatus status, String detail, String code, Map<String, Object> args) {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
		problem.setProperty("code", code);
		if (!args.isEmpty()) {
			problem.setProperty("args", args);
		}
		return addRequestInfo(problem);
	}

	/**
	 * Adds the request id, leaves the code for the access log line, and logs the whole problem
	 * of a 4xx at DEBUG (it can contain user data, so DEBUG is only enabled locally).
	 */
	private static ProblemDetail addRequestInfo(ProblemDetail problem) {
		String requestId = MDC.get(RequestLoggingFilter.REQUEST_ID_MDC_KEY);
		if (requestId != null) {
			problem.setProperty("requestId", requestId);
		}
		RequestAttributes request = RequestContextHolder.getRequestAttributes();
		if (request != null && problem.getProperties() != null) {
			request.setAttribute(RequestLoggingFilter.ERROR_CODE_ATTRIBUTE, problem.getProperties().get("code"),
					RequestAttributes.SCOPE_REQUEST);
		}
		if (problem.getStatus() < 500) {
			log.debug("Error {}: {} {}", problem.getStatus(), problem.getDetail(), problem.getProperties());
		}
		return problem;
	}

	private static String constraintName(DataIntegrityViolationException ex) {
		for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
			if (cause instanceof ConstraintViolationException violation) {
				return violation.getConstraintName();
			}
		}
		return "unknown";
	}
}
