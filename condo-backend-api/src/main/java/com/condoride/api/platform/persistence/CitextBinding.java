package com.condoride.api.platform.persistence;

/** PostgreSQL {@code citext} as {@link String}; parameters are cast so equality stays case-insensitive. */
public class CitextBinding extends CastStringBinding {

	public CitextBinding() {
		super("citext");
	}

}
