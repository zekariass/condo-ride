package com.condoride.api.reporting.application;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.stream.Collectors;

import com.condoride.api.platform.time.TimeConfig;

/**
 * A CSV file in the making (RFC 4180, UTF-8 with a byte order mark so that spreadsheets read Amharic names), on disk
 * because positions can be many. The first line names the columns.
 */
final class CsvFile implements AutoCloseable {

	private final Path path;

	private final MessageDigest digest;

	private final BufferedWriter out;

	private int lines = -1;

	CsvFile(String... columns) {
		try {
			this.path = Files.createTempFile("export-", ".csv");
			this.digest = MessageDigest.getInstance("SHA-256");
			this.out = new BufferedWriter(new OutputStreamWriter(
					new DigestOutputStream(Files.newOutputStream(path), digest), StandardCharsets.UTF_8));
			out.write('\uFEFF');
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
		line((Object[]) columns);
	}

	/** Times come out in Addis Ababa with their offset, {@code null} as nothing. */
	void line(Object... values) {
		try {
			out.write(Arrays.stream(values).map(CsvFile::cell).collect(Collectors.joining(",")));
			out.write("\r\n");
			lines++;
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}

	static String cell(Object value) {
		return switch (value) {
			case null -> "";
			case Instant at -> DateTimeFormatter.ISO_OFFSET_DATE_TIME
				.format(at.truncatedTo(ChronoUnit.SECONDS).atZone(TimeConfig.ADDIS_ABABA));
			case String text -> quoted(text);
			default -> value.toString();
		};
	}

	/** Spreadsheets run a text that starts like a formula: names and reasons are other people's words. */
	private static String quoted(String text) {
		String safe = !text.isEmpty() && "=+-@\t\r".indexOf(text.charAt(0)) >= 0 ? "'" + text : text;
		return safe.chars().anyMatch(c -> c == ',' || c == '"' || c == '\n' || c == '\r')
				? '"' + safe.replace("\"", "\"\"") + '"' : safe;
	}

	/** Nothing can be added any more. */
	Finished finish() {
		try {
			out.close();
			return new Finished(path, lines, Files.size(path), HexFormat.of().formatHex(digest.digest()));
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}

	/** Throws an unfinished file away. */
	@Override
	public void close() {
		try {
			out.close();
			Files.deleteIfExists(path);
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}

	/** @param lines without the heading */
	record Finished(Path path, int lines, long sizeBytes, String sha256) {
	}

}
