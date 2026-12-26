package com.condoride.api.geo.application;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import com.condoride.api.admin.application.AuditTrail;
import com.condoride.api.geo.application.GeoCommands.PeakHoursInput;
import com.condoride.api.geo.application.RouteCatalog.Window;
import com.condoride.api.geo.application.RouteViews.RoutePeakHours;
import com.condoride.api.geo.application.RouteViews.ServiceWindow;
import com.condoride.api.geo.domain.GeoTypes.DirectionType;
import com.condoride.api.geo.domain.RouteStatus;
import com.condoride.api.geo.infrastructure.RouteStore;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.jooq.geo.tables.records.RoutesRecord;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * When a route is busiest (product requirements §10.8): its own peak hours, or the usual ones. A route is one
 * direction, so the way out and the way back have different ones.
 */
@Service
public class PeakHours {

	private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");

	private static final Comparator<Window> IN_ORDER = Comparator.comparing(Window::day).thenComparing(Window::start);

	private final RouteStore routes;

	private final AuditTrail audit;

	private final Clock clock;

	private final List<Window> usual;

	PeakHours(RouteStore routes, AuditTrail audit, Clock clock, PeakHoursProperties properties) {
		this.routes = routes;
		this.audit = audit;
		this.clock = clock;
		this.usual = properties.usual()
			.stream()
			.flatMap(entry -> entry.weekdays()
				.stream()
				.map(day -> new Window(DayOfWeek.of(day), LocalTime.parse(entry.start()), LocalTime.parse(entry.end()))))
			.sorted(IN_ORDER)
			.toList();
	}

	/** In the order of the week, with an entry for every route that exists; empty for a route without peak hours. */
	public Map<UUID, List<Window>> of(Collection<UUID> routeIds) {
		return routeIds.isEmpty() ? Map.of() : windows(routes.findByIds(routeIds));
	}

	/** Every route that is not retired, by code. */
	public List<RoutePeakHours> list() {
		return views(routes.findAll(null, List.of(RouteStatus.ACTIVE, RouteStatus.PAUSED, RouteStatus.DRAFT)));
	}

	@Transactional
	public RoutePeakHours replace(Actor actor, UUID routeId, PeakHoursInput input) {
		boolean own = input.windows() != null;
		List<Window> windows = own ? RouteService.windows(input.windows(), "windows") : List.of();
		RoutePeakHours before = views(List.of(locked(routeId))).getFirst();
		routes.replacePeakWindows(routeId, own, windows, clock.instant());
		RoutePeakHours after = views(List.of(locked(routeId))).getFirst();
		audit.record(actor.entry("GEO_ROUTE_PEAK_HOURS_REPLACED", "ROUTE", routeId).before(before).after(after));
		return after;
	}

	private RoutesRecord locked(UUID routeId) {
		return routes.lock(routeId).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
	}

	private Map<UUID, List<Window>> windows(List<RoutesRecord> rows) {
		Map<UUID, List<Window>> own = routes.peakWindows(rows.stream()
			.filter(RoutesRecord::getOwnPeakHours)
			.map(RoutesRecord::getId)
			.collect(Collectors.toSet()));
		Map<UUID, List<Window>> all = new HashMap<>();
		rows.forEach(route -> all.put(route.getId(),
				route.getOwnPeakHours() ? own.getOrDefault(route.getId(), List.of()) : usual));
		return all;
	}

	private List<RoutePeakHours> views(List<RoutesRecord> rows) {
		Map<UUID, List<Window>> windows = windows(rows);
		return rows.stream()
			.map(route -> new RoutePeakHours(route.getId(), route.getCode(), route.getNameEn(), route.getNameAm(),
					DirectionType.valueOf(route.getDirectionType()), RouteStatus.valueOf(route.getStatus()),
					route.getOwnPeakHours(),
					windows.get(route.getId())
						.stream()
						.map(window -> new ServiceWindow(window.day().getValue(), window.start().format(HH_MM),
								window.end().format(HH_MM)))
						.toList()))
			.toList();
	}

}
