package com.condoride.api.admin.application;

/**
 * Writes {@code admin.audit_logs}. Every admin mutation records one entry in the same transaction as the change, so
 * a rolled-back change leaves no audit row and a committed one always has its row.
 *
 * <pre>{@code
 * audit.record(AuditEntry.staff(staffId, "GEO_ROUTE_CREATED", "ROUTE", route.id().toString())
 *     .after(route).reason(request.reason()));
 * }</pre>
 *
 * The caller's IP address and correlation ID are taken from the current request.
 */
public interface AuditTrail {

	void record(AuditEntry entry);

}
