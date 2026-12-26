package com.condoride.api.reporting.application;

import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Set;

import io.swagger.v3.oas.annotations.media.Schema;

/** What an authority can ask for, who may make the file, and how many days it may hold. */
@Schema(name = "ExportKind")
public enum ExportKind {

	/** One line per trip. */
	TRIPS(ExportKind.OPERATIONS, RouteReports.MOST_DAYS),

	/** Vehicles that had a trip in the time. */
	VEHICLES(ExportKind.OPERATIONS, RouteReports.MOST_DAYS),

	/** Drivers who had a trip in the time. */
	DRIVERS(ExportKind.OPERATIONS, RouteReports.MOST_DAYS),

	/** Where the vehicles were during their trips: many lines, and the most telling ones. */
	POSITIONS(ExportKind.OPERATIONS, 7),

	/** One line per driver, a year at most. */
	DRIVER_EARNINGS(ExportKind.FINANCE, 366);

	private static final String OPERATIONS = "PLATFORM_ADMIN,OPERATIONS_MANAGER";

	private static final String FINANCE = "FINANCE_OFFICER,FINANCE_APPROVER";

	private final Set<String> roles;

	private final int mostDays;

	ExportKind(String roles, int mostDays) {
		this.roles = Set.of(roles.split(","));
		this.mostDays = mostDays;
	}

	int mostDays() {
		return mostDays;
	}

	boolean allowedTo(Collection<String> heldRoles) {
		return heldRoles.stream().anyMatch(roles::contains);
	}

	static List<ExportKind> allowed(Collection<String> heldRoles) {
		return Arrays.stream(values()).filter(kind -> kind.allowedTo(heldRoles)).toList();
	}

}
