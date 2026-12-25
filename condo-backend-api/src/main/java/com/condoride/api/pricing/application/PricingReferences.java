package com.condoride.api.pricing.application;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.condoride.api.fleet.application.VehicleCategories;
import com.condoride.api.geo.application.RouteService;
import com.condoride.api.geo.application.RouteViews.RouteDetail;
import com.condoride.api.identity.application.AccountDirectory;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.platform.web.problem.FieldErrors;
import com.condoride.api.pricing.infrastructure.RuleStore.Rule;

import org.springframework.stereotype.Component;

/** What pricing reads from other modules: routes, vehicle categories and staff names. */
@Component
class PricingReferences {

	private final RouteService routes;

	private final VehicleCategories categories;

	private final AccountDirectory accounts;

	PricingReferences(RouteService routes, VehicleCategories categories, AccountDirectory accounts) {
		this.routes = routes;
		this.categories = categories;
		this.accounts = accounts;
	}

	/** The route with its current version. */
	RouteDetail route(UUID routeId, String field) {
		RouteDetail route;
		try {
			route = routes.get(routeId);
		}
		catch (ApiException ex) {
			if (ex.code() == ErrorCode.NOT_FOUND) {
				throw FieldErrors.of(field, "unknown route");
			}
			throw ex;
		}
		if ("RETIRED".equals(String.valueOf(route.status()))) {
			throw FieldErrors.of(field, "the route is retired");
		}
		return route;
	}

	/** Like {@link #route}, for a route that must have a version in effect. */
	RouteDetail routeWithStops(UUID routeId, String field) {
		RouteDetail route = route(routeId, field);
		if (route.currentVersion() == null) {
			throw FieldErrors.of(field, "the route has no version in effect");
		}
		return route;
	}

	void requireCategory(String code, String field) {
		if (categories.active().stream().noneMatch(category -> category.code().equals(code))) {
			throw FieldErrors.of(field, "unknown vehicle category");
		}
	}

	Map<UUID, String> routeCodes() {
		return routes.list(null, null).stream().collect(Collectors.toMap(route -> route.id(), route -> route.code()));
	}

	/** Names of everyone who created, submitted or approved these rules. */
	Function<UUID, String> staffNames(Collection<Rule> rules) {
		Map<UUID, String> names = accounts.staffNames(rules.stream()
			.flatMap(rule -> Stream.of(rule.createdBy(), rule.submittedBy(), rule.approvedBy()))
			.filter(id -> id != null)
			.collect(Collectors.toSet()));
		return id -> id == null ? null : names.get(id);
	}

}
