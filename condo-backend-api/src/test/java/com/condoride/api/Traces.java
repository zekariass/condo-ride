package com.condoride.api;

import java.util.List;
import java.util.stream.Stream;

import org.jooq.DSLContext;

/** Looks for something about a person in every table there is, also in those nobody thought of. */
public final class Traces {

	private Traces() {
	}

	/** {@code schema.table: marker} for every table with a row that says one of these anywhere. */
	public static List<String> of(DSLContext db, String... markers) {
		return db.fetch("SELECT format('%I.%I', table_schema, table_name) FROM information_schema.tables "
				+ "WHERE table_type = 'BASE TABLE' AND table_schema NOT IN ('pg_catalog', 'information_schema', 'public') "
				+ "ORDER BY 1")
			.getValues(0, String.class)
			.stream()
			.flatMap(table -> Stream.of(markers)
				.filter(marker -> db
					.fetchValue("SELECT EXISTS (SELECT 1 FROM " + table + " t WHERE position(? IN t::text) > 0)", marker)
					.equals(true))
				.map(marker -> table + ": " + marker))
			.toList();
	}

	/** As if the time to change one's mind were over. */
	public static void due(DSLContext db, java.util.UUID userId) {
		db.execute("UPDATE identity.account_closures SET requested_at = requested_at - interval '15 days', "
				+ "erase_after = erase_after - interval '15 days' WHERE user_id = ? AND cancelled_at IS NULL", userId);
	}

}
