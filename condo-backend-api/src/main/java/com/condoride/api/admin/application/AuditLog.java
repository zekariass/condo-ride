package com.condoride.api.admin.application;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import com.condoride.api.admin.application.ApprovalViews.StaffReference;
import com.condoride.api.admin.infrastructure.AuditLogStore;
import com.condoride.api.admin.infrastructure.AuditLogStore.Position;
import com.condoride.api.platform.time.TimeConfig;
import com.condoride.api.platform.web.paging.CursorPage;
import com.condoride.api.platform.web.paging.Cursors;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.platform.web.problem.FieldErrors;
import com.condoride.jooq.admin.tables.records.AuditLogsRecord;
import io.swagger.v3.oas.annotations.media.Schema;
import org.jooq.JSONB;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Reading {@code admin.audit_logs} (API specification §2.9.15). {@link AuditTrail} writes it. */
@Service
public class AuditLog {

	private static final String STAFF = "STAFF";

	private final AuditLogStore store;

	private final StaffNames staffNames;

	private final JsonMapper json;

	AuditLog(AuditLogStore store, StaffNames staffNames, JsonMapper json) {
		this.store = store;
		this.staffNames = staffNames;
		this.json = json;
	}

	/** Newest first. */
	@Transactional(readOnly = true)
	public CursorPage<Entry> list(Filter filter, String cursor, Integer limit) {
		if (filter.from() != null && filter.to() != null && filter.to().isBefore(filter.from())) {
			throw FieldErrors.of("to", "must not be before from");
		}
		int size = Cursors.limit(limit);
		List<AuditLogsRecord> rows = store.list(filter, startOf(filter.from()),
				filter.to() == null ? null : startOf(filter.to().plusDays(1)), position(cursor), size + 1);
		List<AuditLogsRecord> page = rows.subList(0, Math.min(size, rows.size()));
		Map<UUID, String> names = staffNames.fullNames(page.stream()
			.filter(row -> STAFF.equals(row.getActorType()))
			.map(AuditLogsRecord::getActorId)
			.collect(Collectors.toSet()));
		List<Entry> items = page.stream().map(row -> entry(row, names)).toList();
		return rows.size() <= size ? CursorPage.last(items)
				: new CursorPage<>(items,
						Cursors.encode(page.getLast().getAt().toString(), page.getLast().getId().toString()));
	}

	private Entry entry(AuditLogsRecord row, Map<UUID, String> names) {
		return new Entry(row.getId().toString(), row.getAt(), ActorType.valueOf(row.getActorType()),
				row.getActorId() == null ? null
						: new StaffReference(row.getActorId(), names.getOrDefault(row.getActorId(), "")),
				row.getActorRole(), row.getAction(), row.getTargetType(), row.getTargetId(), tree(row.getBefore()),
				tree(row.getAfter()), row.getReason(), row.getIp(), row.getCorrelationId());
	}

	private JsonNode tree(JSONB value) {
		return value == null ? null : json.readTree(value.data());
	}

	private static Instant startOf(LocalDate day) {
		return day == null ? null : day.atStartOfDay(TimeConfig.ADDIS_ABABA).toInstant();
	}

	private static Position position(String cursor) {
		if (cursor == null || cursor.isBlank()) {
			return null;
		}
		List<String> parts = Cursors.decode(cursor, 2);
		try {
			return new Position(Instant.parse(parts.get(0)), Long.parseLong(parts.get(1)));
		}
		catch (DateTimeException | NumberFormatException ex) {
			throw new ApiException(ErrorCode.VALIDATION_FAILED, "problem.cursor.invalid");
		}
	}

	/**
	 * Everything is optional.
	 *
	 * @param action the start of it: {@code DRIVER} finds {@code DRIVER_APPROVED} and its like, but not {@code DRIVERS_…}
	 * @param from days in Addis Ababa, like {@code to}, both included
	 */
	public record Filter(String action, UUID actorId, String targetType, String targetId, LocalDate from, LocalDate to) {
	}

	@Schema(name = "AuditActorType")
	public enum ActorType {

		STAFF, USER, SYSTEM

	}

	/**
	 * @param actor absent for SYSTEM; the name is empty for a passenger or driver
	 * @param before what it was, in the words of the program; which members are there depends on the action
	 */
	@Schema(name = "AuditEntry")
	public record Entry(String id, Instant at, ActorType actorType, @Schema(nullable = true) StaffReference actor,
			@Schema(types = { "string", "null" }) String actorRole, String action,
			@Schema(types = { "string", "null" }) String targetType,
			@Schema(types = { "string", "null" }) String targetId,
			@Schema(types = { "object", "null" }) JsonNode before, @Schema(types = { "object", "null" }) JsonNode after,
			@Schema(types = { "string", "null" }) String reason, @Schema(types = { "string", "null" }) String ip,
			@Schema(types = { "string", "null" }) String correlationId) {
	}

}
