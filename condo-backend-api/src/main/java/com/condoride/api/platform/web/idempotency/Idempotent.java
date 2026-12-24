package com.condoride.api.platform.web.idempotency;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a state-changing endpoint as (I) in the API specification (§1.4). The caller must send an
 * {@code Idempotency-Key} header; a repeat with the same key and body returns the stored response,
 * and the same key with a different body is rejected with {@code IDEMPOTENCY_KEY_REUSED}.
 */
@Documented
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface Idempotent {

	String HEADER = "Idempotency-Key";

	String REPLAYED_HEADER = "Idempotent-Replayed";

}
