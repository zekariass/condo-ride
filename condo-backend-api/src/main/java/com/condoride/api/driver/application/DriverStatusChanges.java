package com.condoride.api.driver.application;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import com.condoride.api.driver.application.DriverEvents.DriverStatusChanged;
import com.condoride.api.driver.domain.DriverProfile;
import com.condoride.api.driver.domain.DriverStatus;
import com.condoride.api.driver.infrastructure.DriverProfileStore;
import com.condoride.api.driver.infrastructure.StatusHistoryStore;
import com.condoride.api.platform.id.Ids;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** The only way a driver's status changes: checks the transition, then writes the profile, its history and the event. */
@Component
class DriverStatusChanges {

	private final DriverProfileStore profiles;

	private final StatusHistoryStore history;

	private final ApplicationEventPublisher events;

	private final Clock clock;

	DriverStatusChanges(DriverProfileStore profiles, StatusHistoryStore history, ApplicationEventPublisher events,
			Clock clock) {
		this.profiles = profiles;
		this.history = history;
		this.events = events;
		this.clock = clock;
	}

	@Transactional(propagation = Propagation.MANDATORY)
	void applied(UUID driverId) {
		record(driverId, null, DriverStatus.APPLICANT, null, Actor.driver(driverId), clock.instant());
	}

	/**
	 * @param locked the profile, locked in this transaction
	 * @param reason shown to the driver for CHANGES_REQUESTED, REJECTED and SUSPENDED
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	DriverProfile move(DriverProfile locked, DriverStatus to, String reason, Actor actor) {
		if (!locked.status().canMoveTo(to)) {
			throw notAllowed(locked, to);
		}
		Instant now = clock.instant();
		DriverProfile changed = new DriverProfile(locked.userId(), locked.operatorType(), to, locked.firstName(),
				locked.lastName(), locked.licenceGrade(),
				to == DriverStatus.CHANGES_REQUESTED || to == DriverStatus.REJECTED ? reason
						: to == DriverStatus.SUBMITTED || to == DriverStatus.APPROVED ? null : locked.reviewNote(),
				to == DriverStatus.SUSPENDED ? reason : null,
				to == DriverStatus.SUBMITTED ? now : locked.submittedAt(),
				to == DriverStatus.APPROVED && locked.approvedAt() == null ? now : locked.approvedAt());
		profiles.updateStatus(changed);
		record(locked.userId(), locked.status(), to, reason, actor, now);
		return changed;
	}

	static ApiException notAllowed(DriverProfile profile, DriverStatus to) {
		return new ApiException(ErrorCode.INVALID_STATE, "problem.driver.statusTransition", profile.status(), to);
	}

	private void record(UUID driverId, DriverStatus from, DriverStatus to, String reason, Actor actor, Instant now) {
		history.insert(Ids.newId(), driverId,
				new StatusHistoryStore.Entry(from, to, reason, actor.type(), actor.id(), now));
		events.publishEvent(new DriverStatusChanged(Ids.newId(), driverId, from, to, now));
	}

}
