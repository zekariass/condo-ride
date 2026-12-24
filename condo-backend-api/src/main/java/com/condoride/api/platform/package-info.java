/**
 * Shared kernel used by every module: identifiers, money, time, the HTTP error format, idempotency,
 * correlation IDs, pagination, security configuration, persistence helpers and the outbox jobs.
 * It holds no business rules and owns only the {@code platform} schema.
 */
@ApplicationModule(displayName = "Platform", type = ApplicationModule.Type.OPEN)
package com.condoride.api.platform;

import org.springframework.modulith.ApplicationModule;
