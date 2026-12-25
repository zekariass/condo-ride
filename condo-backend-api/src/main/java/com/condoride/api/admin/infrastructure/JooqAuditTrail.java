package com.condoride.api.admin.infrastructure;

import com.condoride.api.admin.application.AuditEntry;
import com.condoride.api.admin.application.AuditTrail;
import com.condoride.api.platform.web.CorrelationId;
import org.jooq.DSLContext;
import org.jooq.JSONB;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import static com.condoride.jooq.admin.Tables.AUDIT_LOGS;

@Repository
class JooqAuditTrail implements AuditTrail {

	private final DSLContext db;

	private final JsonMapper json;

	JooqAuditTrail(DSLContext db, JsonMapper json) {
		this.db = db;
		this.json = json;
	}

	@Override
	@Transactional(propagation = Propagation.MANDATORY)
	public void record(AuditEntry entry) {
		db.insertInto(AUDIT_LOGS)
			.set(AUDIT_LOGS.ACTOR_TYPE, entry.actorType())
			.set(AUDIT_LOGS.ACTOR_ID, entry.actorId())
			.set(AUDIT_LOGS.ACTOR_ROLE, entry.actorRole())
			.set(AUDIT_LOGS.ACTION, entry.action())
			.set(AUDIT_LOGS.TARGET_TYPE, entry.targetType())
			.set(AUDIT_LOGS.TARGET_ID, entry.targetId())
			.set(AUDIT_LOGS.BEFORE, toJson(entry.before()))
			.set(AUDIT_LOGS.AFTER, toJson(entry.after()))
			.set(AUDIT_LOGS.REASON, entry.reason())
			.set(AUDIT_LOGS.IP, clientIp())
			.set(AUDIT_LOGS.CORRELATION_ID, CorrelationId.current())
			.execute();
	}

	private JSONB toJson(Object value) {
		return value == null ? null : JSONB.valueOf(json.writeValueAsString(value));
	}

	private static String clientIp() {
		return RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes
				? attributes.getRequest().getRemoteAddr() : null;
	}

}
