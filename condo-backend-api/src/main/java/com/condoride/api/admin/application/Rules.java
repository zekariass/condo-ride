package com.condoride.api.admin.application;

import java.util.Map;

/**
 * What counts now. Every call reads PostgreSQL, so that a change counts at once on every instance: ask once per request,
 * not once per item.
 */
public interface Rules {

	/** @param key of a declared {@link Rule} */
	Values current(String key);

	/** @param version stored with whatever was decided by these values */
	record Values(int version, Map<String, Integer> byName) {

		public int get(String name) {
			Integer value = byName.get(name);
			if (value == null) {
				throw new IllegalArgumentException("no such field: " + name);
			}
			return value;
		}

		public boolean on(String name) {
			return get(name) == 1;
		}

	}

}
