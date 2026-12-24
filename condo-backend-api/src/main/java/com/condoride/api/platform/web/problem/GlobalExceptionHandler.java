package com.condoride.api.platform.web.problem;

import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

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
 */
@RestControllerAdvice
class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

	private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

	private final Problems problems;

	GlobalExceptionHandler(Problems problems) {
		this.problems = problems;
	}

	@ExceptionHandler(ApiException.class)
	ResponseEntity<ProblemDetail> handleApiException(ApiException ex) {
		ProblemDetail problem = problems.of(ex);
		return ResponseEntity.status(problem.getStatus()).body(problem);
	}

	@ExceptionHandler(AccessDeniedException.class)
	ResponseEntity<ProblemDetail> handleAccessDenied(AccessDeniedException ex) {
		return respond(ErrorCode.FORBIDDEN);
	}

	@ExceptionHandler(AuthenticationException.class)
	ResponseEntity<ProblemDetail> handleAuthentication(AuthenticationException ex) {
		return respond(ErrorCode.UNAUTHENTICATED);
	}

	@ExceptionHandler(Exception.class)
	ResponseEntity<ProblemDetail> handleUnexpected(Exception ex) {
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

	private ResponseEntity<ProblemDetail> respond(ErrorCode code) {
		ProblemDetail problem = problems.of(code);
		return ResponseEntity.status(problem.getStatus()).body(problem);
	}

}
