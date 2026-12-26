package com.condoride.api.reward.application;

import java.util.Collection;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.condoride.api.geo.application.RouteCatalog;
import com.condoride.api.geo.application.RouteCatalog.Route;
import com.condoride.api.reward.application.RewardViews.RouteRef;
import com.condoride.jooq.reward.tables.records.ProgrammesRecord;

import org.springframework.stereotype.Component;

/** The names of the routes that programmes are limited to. */
@Component
class ProgrammeRoutes {

	private final RouteCatalog routes;

	ProgrammeRoutes(RouteCatalog routes) {
		this.routes = routes;
	}

	/** By programme id; empty for a programme of all routes. */
	Map<UUID, List<RouteRef>> of(Collection<ProgrammesRecord> programmes) {
		Map<UUID, Route> found = routes
			.routes(programmes.stream().flatMap(row -> Stream.of(row.getRouteIds())).collect(Collectors.toSet()));
		return programmes.stream()
			.collect(Collectors.toMap(ProgrammesRecord::getId,
					row -> Stream.of(row.getRouteIds())
						.map(found::get)
						.filter(Objects::nonNull)
						.map(route -> new RouteRef(route.id(), route.code(), route.nameEn(), route.nameAm()))
						.toList()));
	}

	Set<UUID> known(Collection<UUID> ids) {
		return routes.routes(ids).keySet();
	}

}
