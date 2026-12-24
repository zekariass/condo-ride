package com.condoride.api.admin.application;

import java.util.Map;

/** Read access to {@code admin.feature_flags}. The server enforces flags; clients only see the visible ones. */
public interface FeatureFlags {

	/** Unknown flags are treated as disabled. */
	boolean isEnabled(String key);

	/** Flags marked {@code client_visible}, keyed by flag key. */
	Map<String, Boolean> clientVisible();

}
