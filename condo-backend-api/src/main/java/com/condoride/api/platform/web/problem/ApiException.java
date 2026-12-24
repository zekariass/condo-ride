package com.condoride.api.platform.web.problem;

import java.util.Map;

/**
 * A business error that becomes an RFC 9457 problem response with a stable {@link ErrorCode}.
 * The localised {@code detail} comes from {@code messages*.properties} key {@code problem.<CODE>.detail}
 * unless {@code detailKey} names another message.
 */
public class ApiException extends RuntimeException {

	private final ErrorCode code;

	private final String detailKey;

	private final Object[] detailArgs;

	private final Map<String, Object> properties;

	public ApiException(ErrorCode code) {
		this(code, null, new Object[0], Map.of());
	}

	public ApiException(ErrorCode code, String detailKey, Object... detailArgs) {
		this(code, detailKey, detailArgs, Map.of());
	}

	public ApiException(ErrorCode code, String detailKey, Object[] detailArgs, Map<String, Object> properties) {
		super(code.name());
		this.code = code;
		this.detailKey = detailKey;
		this.detailArgs = detailArgs == null ? new Object[0] : detailArgs.clone();
		this.properties = Map.copyOf(properties);
	}

	public ErrorCode code() {
		return code;
	}

	public String detailKey() {
		return detailKey;
	}

	public Object[] detailArgs() {
		return detailArgs.clone();
	}

	/** Extra problem members, for example {@code alternatives}. */
	public Map<String, Object> properties() {
		return properties;
	}

}
