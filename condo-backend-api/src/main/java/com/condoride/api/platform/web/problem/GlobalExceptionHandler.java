package com.condoride.api.platform.web.problem;

import java.sql.SQLException;
import java.sql.SQLTransientConnectionException;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import com.condoride.api.platform.ratelimit.RateLimitedException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Turns every error raised in the MVC layer into an RFC 9457 problem with a stable {@code code}.
 * Unexpected exceptions are logged with the correlation ID and answered with a generic 500 that reveals nothing.
 * <p>
 * A violated database constraint is a 4xx (a rule the request broke that validation did not catch). Its message is
 * never logged or returned: PostgreSQL's text can quote the failing row, phone numbers included. Only the SQLState
 * and the constraint name are logged.
 */
@RestControllerAdvice
class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

	private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

	private static final Duration OVERLOAD_RETRY = Duration.ofSeconds(5);

	private final Problems problems;

	GlobalExceptionHandler(Problems problems) {
		this.problems = problems;
	}

	@ExceptionHandler(ApiException.class)
	ResponseEntity<ProblemDetail> handleApiException(ApiException ex) {
		ProblemDetail problem = problems.of(ex);
		ResponseEntity.BodyBuilder response = ResponseEntity.status(problem.getStatus());
		if (ex instanceof RateLimitedException limited) {
			response.header(HttpHeaders.RETRY_AFTER, Long.toString(limited.retryAfter().toSeconds()));
		}
		return response.body(problem);
	}

	@ExceptionHandler(AccessDeniedException.class)
	ResponseEntity<ProblemDetail> handleAccessDenied(AccessDeniedException ex) {
		return respond(ErrorCode.FORBIDDEN);
	}

	@ExceptionHandler(AuthenticationException.class)
	ResponseEntity<ProblemDetail> handleAuthentication(AuthenticationException ex) {
		return respond(ErrorCode.UNAUTHENTICATED);
	}

	@ExceptionHandler(DataIntegrityViolationException.class)
	ResponseEntity<ProblemDetail> handleIntegrityViolation(DataIntegrityViolationException ex) {
		return integrityViolation(ex);
	}

	/** jOOQ's own exception, should it ever arrive untranslated: integrity SQLStates (class 23) only. */
	@ExceptionHandler(org.jooq.exception.DataAccessException.class)
	ResponseEntity<ProblemDetail> handleJooqDataAccess(org.jooq.exception.DataAccessException ex) {
		String sqlState = sqlState(ex);
		if (sqlState != null && sqlState.startsWith("23")) {
			return integrityViolation(ex);
		}
		return handleUnexpected(ex);
	}

	@ExceptionHandler(Exception.class)
	ResponseEntity<ProblemDetail> handleUnexpected(Exception ex) {
		if (noConnection(ex)) {
			// More requests than the database pool can serve: one line each, and an answer that says to come back.
			log.warn("No database connection within the time allowed");
			ProblemDetail problem = problems.of(ErrorCode.SERVICE_UNAVAILABLE);
			return ResponseEntity.status(problem.getStatus())
				.header(HttpHeaders.RETRY_AFTER, Long.toString(OVERLOAD_RETRY.toSeconds()))
				.body(problem);
		}
		log.error("Unhandled exception", ex);
		return respond(ErrorCode.INTERNAL_ERROR);
	}

	@Override
	protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
			HttpHeaders headers, HttpStatusCode status, WebRequest request) {
		List<Map<String, String>> errors = ex.getBindingResult()
			.getAllErrors()
			.stream()
			.map(error -> Map.of("field", error instanceof FieldError fe ? fe.getField() : error.getObjectName(),
					"message", String.valueOf(error.getDefaultMessage())))
			.toList();
		ProblemDetail problem = problems.of(ErrorCode.VALIDATION_FAILED);
		problem.setProperty("errors", errors);
		return ResponseEntity.status(problem.getStatus()).headers(headers).body(problem);
	}

	@Override
	protected ResponseEntity<Object> handleHandlerMethodValidationException(HandlerMethodValidationException ex,
			HttpHeaders headers, HttpStatusCode status, WebRequest request) {
		List<Map<String, String>> errors = ex.getParameterValidationResults()
			.stream()
			.flatMap(result -> result.getResolvableErrors()
				.stream()
				.map(error -> Map.of("field", result.getMethodParameter().getParameterName() == null ? "parameter"
						: result.getMethodParameter().getParameterName(), "message",
						String.valueOf(error.getDefaultMessage()))))
			.toList();
		ProblemDetail problem = problems.of(ErrorCode.VALIDATION_FAILED);
		problem.setProperty("errors", errors);
		return ResponseEntity.status(problem.getStatus()).headers(headers).body(problem);
	}

	/** Every other framework error (404, 405, 415, unreadable body …) keeps its status and gains our members. */
	@Override
	protected ResponseEntity<Object> handleExceptionInternal(Exception ex, Object body, HttpHeaders headers,
			HttpStatusCode statusCode, WebRequest request) {
		ProblemDetail problem = body instanceof ProblemDetail pd ? pd : ProblemDetail.forStatus(statusCode);
		ErrorCode code = ErrorCode.forStatus(statusCode.value());
		// Framework detail texts can echo internals (class names, parse errors); replace them with ours.
		problem.setDetail(null);
		problems.decorate(problem, code);
		return ResponseEntity.status(statusCode).headers(headers).body(problem);
	}

	private ResponseEntity<ProblemDetail> integrityViolation(Exception ex) {
		String sqlState = sqlState(ex);
		log.warn("Database constraint violated: SQLState {}, constraint {}", sqlState, constraintName(ex));
		return switch (sqlState == null ? "" : sqlState) {
			// unique, foreign key, exclusion: the request conflicts with stored data
			case "23505", "23503", "23P01" -> respond(ErrorCode.INVALID_STATE);
			default -> {
				ProblemDetail problem = problems.of(ErrorCode.VALIDATION_FAILED);
				problem.setProperty("errors", List.of());
				yield ResponseEntity.status(problem.getStatus()).body(problem);
			}
		};
	}

	private static boolean noConnection(Throwable ex) {
		for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
			if (cause instanceof SQLTransientConnectionException) {
				return true;
			}
		}
		return false;
	}

	private static String sqlState(Throwable ex) {
		if (ex instanceof org.jooq.exception.DataAccessException jooq && jooq.sqlState() != null
				&& !"00000".equals(jooq.sqlState())) {
			return jooq.sqlState();
		}
		for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
			if (cause instanceof SQLException sql && sql.getSQLState() != null) {
				return sql.getSQLState();
			}
		}
		return null;
	}

	/** From pgjdbc's {@code ServerErrorMessage}; the driver is a runtime dependency only, hence reflection. */
	private static String constraintName(Throwable ex) {
		for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
			if (cause instanceof SQLException) {
				try {
					Object message = cause.getClass().getMethod("getServerErrorMessage").invoke(cause);
					if (message != null) {
						return (String) message.getClass().getMethod("getConstraint").invoke(message);
					}
				}
				catch (ReflectiveOperationException | ClassCastException ignored) {
					// another driver: no constraint name
				}
			}
		}
		return null;
	}

	private ResponseEntity<ProblemDetail> respond(ErrorCode code) {
		ProblemDetail problem = problems.of(code);
		return ResponseEntity.status(problem.getStatus()).body(problem);
	}

}
