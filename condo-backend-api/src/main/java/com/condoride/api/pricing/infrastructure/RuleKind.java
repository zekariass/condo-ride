package com.condoride.api.pricing.infrastructure;

import java.time.Instant;
import java.util.UUID;

import org.jooq.Field;
import org.jooq.Table;

import static com.condoride.jooq.pricing.Tables.COMMISSION_RULES;
import static com.condoride.jooq.pricing.Tables.DISTANCE_FARE_RULES;
import static com.condoride.jooq.pricing.Tables.FARE_TABLES;

/** The rule tables that share the approval life cycle and its columns. The names are used in the audit log. */
public enum RuleKind {

	FARE_TABLE(FARE_TABLES), DISTANCE_RULE(DISTANCE_FARE_RULES), COMMISSION_RULE(COMMISSION_RULES);

	final Table<?> table;

	final Field<UUID> id;

	final Field<String> scope;

	final Field<Integer> version;

	final Field<String> status;

	final Field<Instant> effectiveFrom;

	final Field<Instant> effectiveTo;

	final Field<String> changeNote;

	final Field<String> returnReason;

	final Field<UUID> createdBy;

	final Field<UUID> submittedBy;

	final Field<UUID> approvedBy;

	final Field<UUID[]> contributorIds;

	final Field<Instant> createdAt;

	final Field<Instant> submittedAt;

	final Field<Instant> approvedAt;

	RuleKind(Table<?> table) {
		this.table = table;
		this.id = table.field("id", UUID.class);
		this.scope = table.field("scope", String.class);
		this.version = table.field("version", Integer.class);
		this.status = table.field("status", String.class);
		this.effectiveFrom = table.field("effective_from", Instant.class);
		this.effectiveTo = table.field("effective_to", Instant.class);
		this.changeNote = table.field("change_note", String.class);
		this.returnReason = table.field("return_reason", String.class);
		this.createdBy = table.field("created_by", UUID.class);
		this.submittedBy = table.field("submitted_by", UUID.class);
		this.approvedBy = table.field("approved_by", UUID.class);
		this.contributorIds = table.field("contributor_ids", UUID[].class);
		this.createdAt = table.field("created_at", Instant.class);
		this.submittedAt = table.field("submitted_at", Instant.class);
		this.approvedAt = table.field("approved_at", Instant.class);
	}

}
