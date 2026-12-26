package com.condoride.api.reporting.application;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import com.condoride.api.admin.application.AuditEntry;
import com.condoride.api.admin.application.AuditTrail;
import com.condoride.api.admin.application.StaffNames;
import com.condoride.api.platform.id.Ids;
import com.condoride.api.platform.web.paging.CursorPage;
import com.condoride.api.platform.web.paging.Cursors;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.reporting.application.RouteReports.ReportQuery.Days;
import com.condoride.api.reporting.infrastructure.ExportStore;
import com.condoride.api.reporting.infrastructure.ExportStore.Position;
import com.condoride.jooq.reporting.tables.records.ExportsRecord;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Files for authorities (technical design §6.1 module 17): each is recorded before it leaves, and is not kept. */
@Service
public class Exports {

	private final ExportFiles files;

	private final ExportStore store;

	private final StaffNames staffNames;

	private final AuditTrail audit;

	private final TransactionTemplate transaction;

	private final Clock clock;

	Exports(ExportFiles files, ExportStore store, StaffNames staffNames, AuditTrail audit,
			TransactionTemplate transaction, Clock clock) {
		this.files = files;
		this.store = store;
		this.staffNames = staffNames;
		this.audit = audit;
		this.transaction = transaction;
		this.clock = clock;
	}

	/** The file is complete and recorded when this returns; the caller sends it and closes it. */
	public Download make(UUID staffId, Collection<String> roles, ExportRequest request) {
		if (!request.kind().allowedTo(roles)) {
			throw new ApiException(ErrorCode.FORBIDDEN);
		}
		Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
		Days days = Days.checked(request.from(), request.to(), TripFacts.day(now), request.kind().mostDays());
		CsvFile file = files.write(request.kind(), TripFacts.startOf(days.from()),
				TripFacts.startOf(days.to().plusDays(1)));
		try {
			CsvFile.Finished finished = file.finish();
			ExportsRecord row = new ExportsRecord().setId(Ids.newId())
				.setKind(request.kind().name())
				.setFromDay(days.from())
				.setToDay(days.to())
				.setRecipient(request.recipient().strip())
				.setReason(request.reason().strip())
				.setLines(finished.lines())
				.setSizeBytes(finished.sizeBytes())
				.setSha256(finished.sha256())
				.setMadeBy(staffId)
				.setMadeAt(now);
			transaction.executeWithoutResult(status -> {
				store.insert(row);
				audit.record(AuditEntry.staff(staffId, "EXPORT_MADE", "EXPORT", row.getId().toString())
					.after(new Recorded(request.kind(), days.from(), days.to(), row.getRecipient(), row.getLines(),
							row.getSha256()))
					.reason(row.getReason()));
			});
			return new Download("condo-ride-%s-%s-%s.csv".formatted(
					request.kind().name().toLowerCase().replace('_', '-'), days.from(), days.to()), finished.sizeBytes(),
					finished.path());
		}
		catch (RuntimeException ex) {
			file.close();
			throw ex;
		}
	}

	/** Newest first, only the kinds that the caller may make. */
	public CursorPage<ExportEntry> list(Collection<String> roles, String cursor, Integer limit) {
		int size = Cursors.limit(limit);
		List<ExportsRecord> rows = store.list(ExportKind.allowed(roles), position(cursor), size + 1);
		List<ExportsRecord> page = rows.subList(0, Math.min(size, rows.size()));
		Map<UUID, String> names = staffNames
			.fullNames(page.stream().map(ExportsRecord::getMadeBy).collect(Collectors.toSet()));
		List<ExportEntry> items = page.stream()
			.map(row -> new ExportEntry(row.getId(), ExportKind.valueOf(row.getKind()), row.getFromDay(), row.getToDay(),
					row.getRecipient(), row.getReason(), row.getLines(), row.getSha256(),
					names.getOrDefault(row.getMadeBy(), ""), row.getMadeAt()))
			.toList();
		return rows.size() <= size ? CursorPage.last(items)
				: new CursorPage<>(items,
						Cursors.encode(page.getLast().getMadeAt().toString(), page.getLast().getId().toString()));
	}

	private static Position position(String cursor) {
		if (cursor == null || cursor.isBlank()) {
			return null;
		}
		List<String> parts = Cursors.decode(cursor, 2);
		try {
			return new Position(Instant.parse(parts.get(0)), UUID.fromString(parts.get(1)));
		}
		catch (DateTimeException | IllegalArgumentException ex) {
			throw new ApiException(ErrorCode.VALIDATION_FAILED, "problem.cursor.invalid");
		}
	}

	/** Days in Addis Ababa, both included. */
	@Schema(name = "ExportRequest")
	public record ExportRequest(@NotNull ExportKind kind, @NotNull LocalDate from, @NotNull LocalDate to,
			@Schema(description = "Who receives the file") @NotBlank @Size(max = 120) String recipient,
			@Schema(description = "On what request or duty") @NotBlank @Size(max = 300) String reason) {
	}

	@Schema(name = "ExportEntry")
	public record ExportEntry(UUID id, ExportKind kind, LocalDate from, LocalDate to, String recipient, String reason,
			@Schema(description = "Without the heading") int lines,
			@Schema(description = "SHA-256 of the file, in hex") String sha256, String madeBy, Instant madeAt) {
	}

	private record Recorded(ExportKind kind, LocalDate from, LocalDate to, String recipient, int lines, String sha256) {
	}

	public record Download(String fileName, long sizeBytes, Path path) implements AutoCloseable {

		public void sendTo(OutputStream out) throws IOException {
			Files.copy(path, out);
		}

		@Override
		public void close() {
			try {
				Files.deleteIfExists(path);
			}
			catch (IOException ex) {
				throw new UncheckedIOException(ex);
			}
		}

	}

}
