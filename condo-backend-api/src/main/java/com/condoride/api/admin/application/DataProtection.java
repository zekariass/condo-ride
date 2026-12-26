package com.condoride.api.admin.application;

import java.time.Clock;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.condoride.api.admin.application.ApprovalViews.StaffReference;
import com.condoride.api.admin.application.DataProtectionViews.DataBreach;
import com.condoride.api.admin.application.DataProtectionViews.DataBreachEntry;
import com.condoride.api.admin.application.DataProtectionViews.DataRequest;
import com.condoride.api.admin.application.DataProtectionViews.DataRequestAnswer;
import com.condoride.api.admin.application.DataProtectionViews.NewDataRequest;
import com.condoride.api.admin.application.DataProtectionViews.RequestKind;
import com.condoride.api.admin.application.DataProtectionViews.RequestStatus;
import com.condoride.api.admin.infrastructure.DataProtectionStore;
import com.condoride.api.platform.id.Ids;
import com.condoride.api.platform.time.TimeConfig;
import com.condoride.api.platform.web.paging.CursorPage;
import com.condoride.api.platform.web.paging.Cursors;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.platform.web.problem.FieldErrors;
import com.condoride.jooq.admin.tables.records.DataBreachesRecord;
import com.condoride.jooq.admin.tables.records.DataRequestsRecord;
import org.jooq.Record;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * What people asked about their personal data, and the register of breaches (REG-08). Both are kept to show the
 * authority; doing what a person asks for happens elsewhere. The audit log gets no free text of a request, so that
 * nothing about a person stays there after a deletion.
 */
@Service
public class DataProtection {

	/** Nine digits or more, also with spaces: a phone or ID number. */
	private static final Pattern NUMBER = Pattern.compile("\\d(?: ?\\d){8,}");

	private static final int OLDEST_DAYS = 366;

	private final DataProtectionStore store;

	private final StaffNames staffNames;

	private final AuditTrail audit;

	private final DataProtectionProperties properties;

	private final Clock clock;

	DataProtection(DataProtectionStore store, StaffNames staffNames, AuditTrail audit,
			DataProtectionProperties properties, Clock clock) {
		this.store = store;
		this.staffNames = staffNames;
		this.audit = audit;
		this.properties = properties;
		this.clock = clock;
	}

	/** Open ones: the most urgent first; closed ones: the newest first. */
	@Transactional(readOnly = true)
	public CursorPage<DataRequest> requests(boolean open, String cursor, Integer limit) {
		int size = Cursors.limit(limit);
		return page(store.requests(open, after(cursor, LocalDate::parse), size + 1), size, this::requests,
				row -> Cursors.encode(row.getReceivedOn().toString(), row.getId().toString()));
	}

	@Transactional
	public DataRequest add(UUID staffId, NewDataRequest request) {
		Instant now = now();
		LocalDate today = LocalDate.ofInstant(now, TimeConfig.ADDIS_ABABA);
		FieldErrors errors = new FieldErrors();
		if (request.receivedOn().isAfter(today) || request.receivedOn().isBefore(today.minusDays(OLDEST_DAYS))) {
			errors.add("receivedOn", "must be today or a day of the last year");
		}
		withoutNumbers(errors, "summary", request.summary());
		errors.throwIfAny();
		DataRequestsRecord row = new DataRequestsRecord().setId(Ids.newId())
			.setKind(request.kind().name())
			.setReceivedOn(request.receivedOn())
			.setDueOn(request.receivedOn().plusDays(properties.answerWithinDays()))
			.setCaseCode(request.caseCode())
			.setSummary(request.summary().strip())
			.setStatus(RequestStatus.OPEN.name())
			.setCreatedBy(staffId)
			.setCreatedAt(now);
		store.insert(row);
		audit.record(AuditEntry.staff(staffId, "DATA_REQUEST_ADDED", "DATA_REQUEST", row.getId().toString())
			.after(new RequestAudit(request.kind(), request.receivedOn(), RequestStatus.OPEN)));
		return requests(List.of(row)).getFirst();
	}

	@Transactional
	public DataRequest answer(UUID staffId, UUID id, DataRequestAnswer answer) {
		if (answer.status() == RequestStatus.OPEN) {
			throw FieldErrors.of("status", "must be DONE or REFUSED");
		}
		FieldErrors errors = new FieldErrors();
		withoutNumbers(errors, "outcome", answer.outcome());
		errors.throwIfAny();
		DataRequestsRecord row = store.lockRequest(id).orElseThrow(DataProtection::notFound);
		if (row.getClosedAt() != null) {
			throw closed();
		}
		row.setStatus(answer.status().name()).setOutcome(answer.outcome().strip()).setClosedBy(staffId).setClosedAt(now());
		store.update(row);
		RequestKind kind = RequestKind.valueOf(row.getKind());
		audit.record(AuditEntry.staff(staffId, "DATA_REQUEST_CLOSED", "DATA_REQUEST", id.toString())
			.before(new RequestAudit(kind, row.getReceivedOn(), RequestStatus.OPEN))
			.after(new RequestAudit(kind, row.getReceivedOn(), answer.status())));
		return requests(List.of(row)).getFirst();
	}

	/** Newest first. */
	@Transactional(readOnly = true)
	public CursorPage<DataBreach> breaches(String cursor, Integer limit) {
		int size = Cursors.limit(limit);
		return page(store.breaches(after(cursor, Instant::parse), size + 1), size, this::breaches,
				row -> Cursors.encode(row.getKnownSince().toString(), row.getId().toString()));
	}

	@Transactional
	public DataBreach add(UUID staffId, DataBreachEntry entry) {
		Instant now = now();
		check(entry, now, false);
		DataBreachesRecord row = new DataBreachesRecord().setId(Ids.newId())
			.setCreatedBy(staffId)
			.setCreatedAt(now)
			.setVersion(0);
		fill(row, entry);
		store.insert(row);
		audit.record(AuditEntry.staff(staffId, "DATA_BREACH_ADDED", "DATA_BREACH", row.getId().toString()).after(entry));
		return breaches(List.of(row)).getFirst();
	}

	/** @param close for good, once it is on record what was done and who was told, or why not */
	@Transactional
	public DataBreach change(UUID staffId, UUID id, int version, DataBreachEntry entry, boolean close) {
		Instant now = now();
		check(entry, now, close);
		DataBreachesRecord row = store.lockBreach(id).orElseThrow(DataProtection::notFound);
		if (row.getClosedAt() != null) {
			throw closed();
		}
		if (row.getVersion() != version) {
			throw new ApiException(ErrorCode.INVALID_STATE, "problem.admin.changedMeanwhile");
		}
		DataBreachEntry before = entry(row);
		fill(row, entry);
		row.setVersion(version + 1);
		if (close) {
			row.setClosedBy(staffId).setClosedAt(now);
		}
		store.update(row);
		audit.record(AuditEntry
			.staff(staffId, close ? "DATA_BREACH_CLOSED" : "DATA_BREACH_CHANGED", "DATA_BREACH", id.toString())
			.before(before)
			.after(entry(row)));
		return breaches(List.of(row)).getFirst();
	}

	private static void check(DataBreachEntry entry, Instant now, boolean close) {
		FieldErrors errors = new FieldErrors();
		if (entry.knownSince().isAfter(now)) {
			errors.add("knownSince", "must not be in the future");
		}
		told(errors, "authority", entry.authorityToldAt(), entry.authorityNotTold(), entry.knownSince(), now, close);
		told(errors, "people", entry.peopleToldAt(), entry.peopleNotTold(), entry.knownSince(), now, close);
		if (close && blank(entry.measures())) {
			errors.add("measures", "is needed to close the entry");
		}
		withoutNumbers(errors, "whatHappened", entry.whatHappened());
		withoutNumbers(errors, "affected", entry.affected());
		withoutNumbers(errors, "measures", entry.measures());
		withoutNumbers(errors, "authorityNotTold", entry.authorityNotTold());
		withoutNumbers(errors, "peopleNotTold", entry.peopleNotTold());
		errors.throwIfAny();
	}

	private static void told(FieldErrors errors, String who, Instant at, String whyNot, Instant knownSince, Instant now,
			boolean close) {
		if (at != null && !blank(whyNot)) {
			errors.add(who + "NotTold", "only without " + who + "ToldAt");
		}
		if (at != null && (at.isAfter(now) || at.isBefore(knownSince))) {
			errors.add(who + "ToldAt", "must be after knownSince and not in the future");
		}
		if (close && at == null && blank(whyNot)) {
			errors.add(who + "ToldAt", "is needed to close the entry, or why not");
		}
	}

	private static void withoutNumbers(FieldErrors errors, String field, String text) {
		if (text != null && NUMBER.matcher(text).find()) {
			errors.add(field, "must not contain a phone or ID number");
		}
	}

	private static void fill(DataBreachesRecord row, DataBreachEntry entry) {
		row.setKnownSince(micros(entry.knownSince()))
			.setWhatHappened(entry.whatHappened().strip())
			.setAffected(entry.affected().strip())
			.setMeasures(words(entry.measures()))
			.setAuthorityToldAt(micros(entry.authorityToldAt()))
			.setAuthorityNotTold(words(entry.authorityNotTold()))
			.setPeopleToldAt(micros(entry.peopleToldAt()))
			.setPeopleNotTold(words(entry.peopleNotTold()));
	}

	private static DataBreachEntry entry(DataBreachesRecord row) {
		return new DataBreachEntry(row.getKnownSince(), row.getWhatHappened(), row.getAffected(), row.getMeasures(),
				row.getAuthorityToldAt(), row.getAuthorityNotTold(), row.getPeopleToldAt(), row.getPeopleNotTold());
	}

	private List<DataRequest> requests(List<DataRequestsRecord> rows) {
		Map<UUID, String> names = names(
				rows.stream().flatMap(row -> Stream.of(row.getCreatedBy(), row.getClosedBy())));
		return rows.stream()
			.map(row -> new DataRequest(row.getId(), RequestKind.valueOf(row.getKind()), row.getReceivedOn(),
					row.getDueOn(), row.getCaseCode(), row.getSummary(), RequestStatus.valueOf(row.getStatus()),
					row.getOutcome(), staff(row.getCreatedBy(), names), row.getCreatedAt(),
					staff(row.getClosedBy(), names), row.getClosedAt()))
			.toList();
	}

	private List<DataBreach> breaches(List<DataBreachesRecord> rows) {
		Map<UUID, String> names = names(
				rows.stream().flatMap(row -> Stream.of(row.getCreatedBy(), row.getClosedBy())));
		return rows.stream()
			.map(row -> new DataBreach(row.getId(), row.getKnownSince(),
					row.getKnownSince().plus(properties.tellWithin()), row.getWhatHappened(), row.getAffected(),
					row.getMeasures(), row.getAuthorityToldAt(), row.getAuthorityNotTold(), row.getPeopleToldAt(),
					row.getPeopleNotTold(), staff(row.getCreatedBy(), names), row.getCreatedAt(),
					staff(row.getClosedBy(), names), row.getClosedAt(), row.getVersion()))
			.toList();
	}

	private Map<UUID, String> names(Stream<UUID> staffIds) {
		return staffNames.fullNames(staffIds.filter(Objects::nonNull).collect(Collectors.toSet()));
	}

	private static StaffReference staff(UUID id, Map<UUID, String> names) {
		return id == null ? null : new StaffReference(id, names.getOrDefault(id, ""));
	}

	/** @param rows one more than {@code size} when there is a next page */
	private static <R extends Record, V> CursorPage<V> page(List<R> rows, int size, Function<List<R>, List<V>> views,
			Function<R, String> cursor) {
		List<R> page = rows.subList(0, Math.min(size, rows.size()));
		return rows.size() <= size ? CursorPage.last(views.apply(page))
				: new CursorPage<>(views.apply(page), cursor.apply(page.getLast()));
	}

	private static <T> DataProtectionStore.Position<T> after(String cursor, Function<String, T> read) {
		if (cursor == null || cursor.isBlank()) {
			return null;
		}
		List<String> parts = Cursors.decode(cursor, 2);
		try {
			return new DataProtectionStore.Position<>(read.apply(parts.get(0)), UUID.fromString(parts.get(1)));
		}
		catch (DateTimeException | IllegalArgumentException ex) {
			throw new ApiException(ErrorCode.VALIDATION_FAILED, "problem.cursor.invalid");
		}
	}

	private Instant now() {
		return micros(clock.instant());
	}

	/** As PostgreSQL keeps it. */
	private static Instant micros(Instant at) {
		return at == null ? null : at.truncatedTo(ChronoUnit.MICROS);
	}

	private static boolean blank(String text) {
		return text == null || text.isBlank();
	}

	private static String words(String text) {
		return blank(text) ? null : text.strip();
	}

	private static ApiException notFound() {
		return new ApiException(ErrorCode.NOT_FOUND);
	}

	private static ApiException closed() {
		return new ApiException(ErrorCode.INVALID_STATE, "problem.dataProtection.closed");
	}

	private record RequestAudit(RequestKind kind, LocalDate receivedOn, RequestStatus status) {
	}

}
