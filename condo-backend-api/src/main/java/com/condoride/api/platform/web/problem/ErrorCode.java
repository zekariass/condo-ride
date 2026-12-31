package com.condoride.api.platform.web.problem;

import java.net.URI;
import java.util.Locale;

import org.springframework.http.HttpStatus;

/**
 * Error codes returned in the {@code code} field of every problem response (API specification §4).
 * Clients branch on the code, never on the localised text. Keep this list and the specification in step.
 */
public enum ErrorCode {

	// Generic
	VALIDATION_FAILED(HttpStatus.BAD_REQUEST),
	MALFORMED_REQUEST(HttpStatus.BAD_REQUEST),
	IDEMPOTENCY_KEY_REQUIRED(HttpStatus.BAD_REQUEST),
	UNAUTHENTICATED(HttpStatus.UNAUTHORIZED),
	TOKEN_EXPIRED(HttpStatus.UNAUTHORIZED),
	FORBIDDEN(HttpStatus.FORBIDDEN),
	NOT_OWNER(HttpStatus.FORBIDDEN),
	OWN_REQUEST(HttpStatus.FORBIDDEN),
	FEATURE_DISABLED(HttpStatus.FORBIDDEN),
	NOT_FOUND(HttpStatus.NOT_FOUND),
	METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED),
	NOT_ACCEPTABLE(HttpStatus.NOT_ACCEPTABLE),
	IDEMPOTENCY_KEY_REUSED(HttpStatus.CONFLICT),
	REQUEST_IN_PROGRESS(HttpStatus.CONFLICT),
	INVALID_STATE(HttpStatus.CONFLICT),
	PRECONDITION_FAILED(HttpStatus.PRECONDITION_FAILED),
	PAYLOAD_TOO_LARGE(HttpStatus.CONTENT_TOO_LARGE),
	UNSUPPORTED_MEDIA_TYPE(HttpStatus.UNSUPPORTED_MEDIA_TYPE),
	RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS),
	INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR),
	SERVICE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE),

	// Sign-in (identity and staff realm)
	OTP_INVALID(HttpStatus.BAD_REQUEST),
	OTP_EXPIRED(HttpStatus.BAD_REQUEST),
	OTP_ATTEMPTS_EXCEEDED(HttpStatus.BAD_REQUEST),
	ACCOUNT_DISABLED(HttpStatus.FORBIDDEN),
	ACCOUNT_IN_USE(HttpStatus.CONFLICT),
	INVALID_CREDENTIALS(HttpStatus.UNAUTHORIZED),
	MFA_REQUIRED(HttpStatus.UNAUTHORIZED),
	MFA_INVALID(HttpStatus.UNAUTHORIZED),

	// Booking conflicts
	SEATS_UNAVAILABLE(HttpStatus.CONFLICT),
	RIDE_NOT_BOOKABLE(HttpStatus.CONFLICT),
	BOOKING_CUTOFF_PASSED(HttpStatus.CONFLICT),
	DUPLICATE_ACTIVE_BOOKING(HttpStatus.CONFLICT),
	JOIN_REQUEST_CLOSED(HttpStatus.CONFLICT),
	OVERLAPPING_BOOKING(HttpStatus.CONFLICT),
	ALREADY_REPEATED(HttpStatus.CONFLICT),
	QUOTE_EXPIRED(HttpStatus.CONFLICT),
	QUOTE_CHANGED(HttpStatus.CONFLICT),
	FARE_NOT_AVAILABLE(HttpStatus.CONFLICT),
	CASH_NOT_AVAILABLE(HttpStatus.CONFLICT),
	DIGITAL_PAYMENT_REQUIRED(HttpStatus.FORBIDDEN),
	PASSENGER_RESTRICTED(HttpStatus.FORBIDDEN),

	// Driver capability and publication
	DRIVER_NOT_ELIGIBLE(HttpStatus.FORBIDDEN),
	VEHICLE_NOT_APPROVED(HttpStatus.FORBIDDEN),
	DOCUMENT_EXPIRED(HttpStatus.FORBIDDEN),
	SEATS_EXCEED_CAPACITY(HttpStatus.UNPROCESSABLE_CONTENT),
	ROUTE_INCOMPATIBLE(HttpStatus.CONFLICT),
	PICKUP_NOT_REACHABLE(HttpStatus.CONFLICT),
	BLOCK_PICKUP_NOT_AVAILABLE(HttpStatus.CONFLICT),
	DETOUR_LIMIT_EXCEEDED(HttpStatus.CONFLICT),
	PICKUP_DISTANCE_EXCEEDED(HttpStatus.CONFLICT),
	JOURNEY_CONFLICT(HttpStatus.CONFLICT),
	COLLECTION_LOCATION_INVALID(HttpStatus.UNPROCESSABLE_CONTENT),
	INVALID_DEPARTURE_POLICY(HttpStatus.UNPROCESSABLE_CONTENT),
	BOOKINGS_UNRESOLVED(HttpStatus.CONFLICT),

	// Payments and driver finance
	HOLD_EXPIRED(HttpStatus.CONFLICT),
	BOOKING_NOT_HELD(HttpStatus.CONFLICT),
	METHOD_UNAVAILABLE(HttpStatus.CONFLICT),
	PROVIDER_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE),
	REFERENCE_ALREADY_USED(HttpStatus.CONFLICT),
	PREPAID_LIMIT_EXCEEDED(HttpStatus.UNPROCESSABLE_CONTENT),
	PAYOUT_BELOW_MINIMUM(HttpStatus.UNPROCESSABLE_CONTENT),
	PAYOUT_DESTINATION_COOLING_OFF(HttpStatus.UNPROCESSABLE_CONTENT),

	// Booking requests
	INVALID_STOPS(HttpStatus.CONFLICT),
	PAYMENT_METHOD_NOT_ALLOWED(HttpStatus.CONFLICT);

	private static final String TYPE_BASE = "https://api.condoride.et/problems/";

	private final HttpStatus status;

	ErrorCode(HttpStatus status) {
		this.status = status;
	}

	public HttpStatus status() {
		return status;
	}

	/** {@code SEATS_UNAVAILABLE} → {@code https://api.condoride.et/problems/seats-unavailable}. */
	public URI type() {
		return URI.create(TYPE_BASE + name().toLowerCase(Locale.ROOT).replace('_', '-'));
	}

	/** The code used when the framework produces an error for a bare HTTP status. */
	public static ErrorCode forStatus(int status) {
		return switch (status) {
			case 400 -> MALFORMED_REQUEST;
			case 401 -> UNAUTHENTICATED;
			case 403 -> FORBIDDEN;
			case 404 -> NOT_FOUND;
			case 405 -> METHOD_NOT_ALLOWED;
			case 406 -> NOT_ACCEPTABLE;
			case 409 -> INVALID_STATE;
			case 412 -> PRECONDITION_FAILED;
			case 413 -> PAYLOAD_TOO_LARGE;
			case 415 -> UNSUPPORTED_MEDIA_TYPE;
			case 429 -> RATE_LIMITED;
			case 503 -> SERVICE_UNAVAILABLE;
			default -> status >= 500 ? INTERNAL_ERROR : MALFORMED_REQUEST;
		};
	}

}
