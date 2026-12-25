package com.condoride.api.identity.application;

import com.condoride.api.identity.domain.PersonNames;
import com.condoride.api.platform.web.problem.FieldErrors;

/** The rules for people's names in request bodies, shared by every module that accepts one ({@link PersonNames}). */
public final class NameRules {

	private NameRules() {
	}

	/** Absent stays absent (keep the stored name); present is stripped, then checked. */
	public static String clean(String field, String value, FieldErrors errors) {
		if (value == null) {
			return null;
		}
		String stripped = PersonNames.strip(value);
		String problem = PersonNames.problem(stripped);
		if (problem != null) {
			errors.add(field, problem);
		}
		return stripped;
	}

}
