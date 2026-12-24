/**
 * Staff RBAC, audit log, dual-control approvals, feature flags and configuration (technical design §6.1 #16, §22).
 * Owns the {@code admin} schema.
 */
@ApplicationModule(displayName = "Admin and configuration")
package com.condoride.api.admin;

import org.springframework.modulith.ApplicationModule;
