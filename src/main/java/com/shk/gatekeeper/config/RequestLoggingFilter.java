package com.shk.gatekeeper.config;

import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Runs first on every request:
 * <ul>
 * <li>gives it a request id: the client's {@code X-Request-Id} when it is valid, otherwise a
 * new UUID. The id is in the MDC (so in every log line of the request) and in the response's
 * {@code X-Request-Id} header;</li>
 * <li>writes one access log line when it ends: method, path (never the query string, which
 * can hold user data), status, the error code when there is one, and the duration, e.g.
 * {@code POST /api/v1/users -> 422 application.unknown (8 ms)}.</li>
 * </ul>
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestLoggingFilter extends OncePerRequestFilter {

	public static final String REQUEST_ID_HEADER = "X-Request-Id";
	public static final String REQUEST_ID_MDC_KEY = "requestId";
	/** Request attribute where {@code GlobalExceptionHandler} leaves the error code for the access log. */
	public static final String ERROR_CODE_ATTRIBUTE = RequestLoggingFilter.class.getName() + ".errorCode";

	/** A client id is only accepted if it is short and safe to write in a log line. */
	private static final Pattern VALID_REQUEST_ID = Pattern.compile("[A-Za-z0-9._-]{1,64}");

	private static final Logger log = LoggerFactory.getLogger(RequestLoggingFilter.class);

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		String requestId = requestId(request.getHeader(REQUEST_ID_HEADER));
		MDC.put(REQUEST_ID_MDC_KEY, requestId);
		response.setHeader(REQUEST_ID_HEADER, requestId);
		long start = System.nanoTime();
		boolean completed = false;
		try {
			chain.doFilter(request, response);
			completed = true;
		} finally {
			// An exception that escapes the chain ends as a 500 in the servlet container.
			int status = completed ? response.getStatus() : 500;
			Object errorCode = request.getAttribute(ERROR_CODE_ATTRIBUTE);
			log.info("{} {} -> {}{} ({} ms)", request.getMethod(), request.getRequestURI(), status,
					errorCode == null ? "" : " " + errorCode,
					TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start));
			MDC.remove(REQUEST_ID_MDC_KEY);
		}
	}

	private static String requestId(String header) {
		return header != null && VALID_REQUEST_ID.matcher(header).matches() ? header : UUID.randomUUID().toString();
	}
}
