package com.condoride.api.platform.security;

import java.util.List;

import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;

/**
 * A development-only endpoint reachable without a token, for example the dev SMS inbox. The bean existing is what
 * opens its paths: {@link SecurityConfig} permits {@link #publicGetPaths()} of every such bean, and the application
 * refuses to start with one unless the {@code local} or {@code test} profile is active. Without such a bean the paths
 * stay behind authentication like everything else.
 */
public interface DevOnlyEndpoint {

	/** Exact paths, opened for {@code GET} only. */
	List<String> publicGetPaths();

	/**
	 * Throws unless the {@code local} or {@code test} profile is active: an allow-list, so a forgotten or misspelt
	 * profile keeps development endpoints off.
	 */
	static void requireDevelopmentProfile(Environment environment, String what) {
		if (!environment.acceptsProfiles(Profiles.of("local", "test"))) {
			throw new IllegalStateException(what + " is allowed only under the local or test profile");
		}
	}

}
