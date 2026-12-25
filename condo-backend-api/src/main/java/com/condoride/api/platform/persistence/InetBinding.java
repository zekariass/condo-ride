package com.condoride.api.platform.persistence;

/** PostgreSQL {@code inet} as {@link String} (for example {@code "192.0.2.10"}). */
public class InetBinding extends CastStringBinding {

	public InetBinding() {
		super("inet");
	}

}
