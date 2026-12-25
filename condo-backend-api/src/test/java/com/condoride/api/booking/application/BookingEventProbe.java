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
