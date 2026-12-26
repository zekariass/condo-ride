package com.condoride.api.driver.application;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.condoride.api.driver.application.DriverEvents.DocumentExpired;
import com.condoride.api.driver.application.DriverEvents.DocumentExpiring;
import com.condoride.api.driver.application.DriverEvents.DocumentReviewed;
import com.condoride.api.driver.application.DriverEvents.DriverStatusChanged;
import com.condoride.api.driver.domain.DocumentStatus;
import com.condoride.api.driver.domain.DocumentType;
import com.condoride.api.driver.domain.DriverStatus;
import com.condoride.api.driver.infrastructure.DriverProfileStore;
import com.condoride.api.notification.application.Notice;
import com.condoride.api.notification.application.Notice.Count;
import com.condoride.api.notification.application.Notice.Param;
import com.condoride.api.notification.application.Notice.Target;
import com.condoride.api.notification.application.Notice.TargetKind;
import com.condoride.api.notification.application.Notice.Word;
import com.condoride.api.notification.application.NoticeType;
import com.condoride.api.notification.application.Notifier;

import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/** Tells drivers what was decided about them and their documents. The officers' words stay in the app. */
@Component
class DriverNotices {

	/** Drivers who have been approved once. */
	private static final Set<DriverStatus> AFTER_APPROVAL = Set.of(DriverStatus.APPROVED, DriverStatus.SUSPENDED);

	private final DriverProfileStore profiles;

	private final Notifier notifier;

	DriverNotices(DriverProfileStore profiles, Notifier notifier) {
		this.profiles = profiles;
		this.notifier = notifier;
	}

	/** Approval also ends a suspension. Applying and submitting are the driver's own doing. */
	@ApplicationModuleListener
	void on(DriverStatusChanged event) {
		NoticeType type = switch (event.to()) {
			case APPROVED -> NoticeType.DRIVER_APPROVED;
			case CHANGES_REQUESTED -> NoticeType.DRIVER_CHANGES_REQUESTED;
			case REJECTED -> NoticeType.DRIVER_REJECTED;
			case SUSPENDED -> NoticeType.DRIVER_SUSPENDED;
			case APPLICANT, SUBMITTED, UNDER_REVIEW, DEACTIVATED -> null;
		};
		if (type != null) {
			send(type, event.driverId(), Map.of(), event.eventId());
		}
	}

	/**
	 * During the review of an application the driver cannot upload anything yet; the decision on the application tells
	 * them everything at once.
	 */
	@ApplicationModuleListener
	void on(DocumentReviewed event) {
		if (event.status() == DocumentStatus.REJECTED && profiles.find(event.driverId())
			.filter(driver -> AFTER_APPROVAL.contains(driver.status()))
			.isPresent()) {
			send(NoticeType.DOCUMENT_REJECTED, event.driverId(), Map.of("document", document(event.type())),
					event.eventId());
		}
	}

	@ApplicationModuleListener
	void on(DocumentExpiring event) {
		send(NoticeType.DOCUMENT_EXPIRING, event.driverId(),
				Map.of("document", document(event.type()), "count", new Count(event.daysLeft())), event.eventId());
	}

	@ApplicationModuleListener
	void on(DocumentExpired event) {
		send(NoticeType.DOCUMENT_EXPIRED, event.driverId(), Map.of("document", document(event.type())), event.eventId());
	}

	private void send(NoticeType type, UUID driverId, Map<String, Param> params, UUID eventId) {
		notifier.send(new Notice(type, driverId, params, new Target(TargetKind.DRIVER_APPLICATION, driverId, Map.of()),
				eventId + ":" + driverId, null, null));
	}

	private static Word document(DocumentType type) {
		return new Word(type.name());
	}

}
