package com.condoride.api.booking.application;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import com.condoride.api.booking.application.BookingEvents.BookingCancelled;
import com.condoride.api.booking.application.BookingEvents.BookingConfirmed;
import com.condoride.api.booking.application.BookingEvents.BookingExpired;

import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/** Receives the booking module's events through the outbox, like a real consumer. */
@Component
class BookingEventProbe {

	private final List<BookingConfirmed> confirmed = new CopyOnWriteArrayList<>();

	private final List<BookingCancelled> cancelled = new CopyOnWriteArrayList<>();

	private final List<BookingExpired> expired = new CopyOnWriteArrayList<>();

	private final List<Object> onTheWay = new CopyOnWriteArrayList<>();

	/** Events of the day of the ride of this type, in the order of arrival. */
	<T> List<T> of(Class<T> type, java.util.function.Predicate<T> which) {
		return onTheWay.stream().filter(type::isInstance).map(type::cast).filter(which).toList();
	}

	@ApplicationModuleListener
	void on(BookingEvents.BookingPendingDriverApproval event) {
		onTheWay.add(event);
	}

	@ApplicationModuleListener
	void on(BookingEvents.BookingDriverAccepted event) {
		onTheWay.add(event);
	}

	@ApplicationModuleListener
	void on(BookingEvents.BookingDriverRejected event) {
		onTheWay.add(event);
	}

	@ApplicationModuleListener
	void on(BookingEvents.PassengerBoarded event) {
		onTheWay.add(event);
	}

	@ApplicationModuleListener
	void on(BookingEvents.PassengerNoShow event) {
		onTheWay.add(event);
	}

	@ApplicationModuleListener
	void on(BookingEvents.PassengerDroppedOff event) {
		onTheWay.add(event);
	}

	@ApplicationModuleListener
	void on(BookingEvents.CashCollectionRecorded event) {
		onTheWay.add(event);
	}

	List<BookingConfirmed> confirmed(UUID bookingId) {
		return confirmed.stream().filter(event -> event.bookingId().equals(bookingId)).toList();
	}

	List<BookingCancelled> cancelled(UUID bookingId) {
		return cancelled.stream().filter(event -> event.bookingId().equals(bookingId)).toList();
	}

	List<BookingExpired> expired(UUID bookingId) {
		return expired.stream().filter(event -> event.bookingId().equals(bookingId)).toList();
	}

	@ApplicationModuleListener
	void on(BookingConfirmed event) {
		confirmed.add(event);
	}

	@ApplicationModuleListener
	void on(BookingCancelled event) {
		cancelled.add(event);
	}

	@ApplicationModuleListener
	void on(BookingExpired event) {
		expired.add(event);
	}

}
