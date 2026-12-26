package com.condoride.api.booking.application;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.condoride.api.IntegrationTest;
import com.condoride.api.booking.application.BookingApi.Passenger;
import com.condoride.api.booking.application.BookingEvents.BookingDriverRejected;
import com.condoride.api.notification.StoredMessages;
import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.ride.application.PublishedRides.Published;
import com.condoride.api.ride.application.RideEvents.RideCancelled;
import com.condoride.api.ride.application.RideEvents.RideNotOperated;
import com.condoride.api.ride.application.RideStatus;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Who hears of a booking: the other side, once, and never why a driver could not drive. */
@IntegrationTest
@Import({ RideRunsStandIn.class, RealtimeStandIn.class })
class BookingNoticesTests {

	@Autowired
	MockMvc mvc;

	@Autowired
	DSLContext db;

	@Autowired
	AccessTokens tokens;

	@Autowired
	RideRunsStandIn runs;

	@Autowired
	HoldExpiry expiry;

	@Autowired
	ApplicationEventPublisher events;

	@Autowired
	TransactionTemplate tx;

	private BookingApi api;

	private OnTheWay way;

	private StoredMessages messages;

	private Passenger hana;

	@BeforeEach
	void setUp() {
		api = new BookingApi(mvc, db, tokens);
		way = new OnTheWay(api, runs);
		messages = new StoredMessages(db);
		hana = api.passenger();
	}

	private void publish(Object event) {
		tx.executeWithoutResult(status -> events.publishEvent(event));
	}

	@Test
	void aBookingAndItsCancellationByThePassenger() throws Exception {
		Published ride = way.today(4);
		UUID booking = api.booked(hana, ride, 0, 4, 2);
		assertThat(messages.to(hana.id())).containsExactly("BOOKING_CONFIRMED");
		assertThat(messages.to(ride.driverId())).containsExactly("SEAT_BOOKED");
		assertThat(messages.target(hana.id(), "BOOKING_CONFIRMED")).isEqualTo("BOOKING " + booking);
		assertThat(messages.target(ride.driverId(), "SEAT_BOOKED")).isEqualTo("DRIVER_RIDE " + ride.id());
		// The driver sees who it is in the app, for as long as they need it.
		assertThat(messages.params(ride.driverId(), "SEAT_BOOKED")).contains("Stop 4", "\"count\": 2")
			.doesNotContain("Hana", "code");

		api.cancel(hana, booking, api.token(hana, booking)).andExpect(status().isOk());
		assertThat(messages.to(hana.id())).containsExactly("BOOKING_CONFIRMED");
		assertThat(messages.to(ride.driverId())).containsExactly("SEAT_BOOKED", "SEAT_CANCELLED");
	}

	@Test
	void aRideCancelledByItsDriver() throws Exception {
		Published ride = way.today(4);
		UUID booking = api.booked(hana, ride, 0, 4, 1);
		messages.to(hana.id());
		api.rides.cancel(ride).andExpect(status().is2xxSuccessful());
		assertThat(messages.to(hana.id())).containsExactly("BOOKING_CONFIRMED", "RIDE_CANCELLED");
		assertThat(messages.target(hana.id(), "RIDE_CANCELLED")).isEqualTo("BOOKING " + booking);
		assertThat(messages.to(ride.driverId())).as("their own doing").containsExactly("SEAT_BOOKED");
	}

	@Test
	void aRideCancelledBecauseOfTheDriverSaysNothingAboutThem() throws Exception {
		Published ride = way.today(4);
		api.booked(hana, ride, 0, 4, 1);
		messages.to(hana.id());
		publish(new RideCancelled(UUID.randomUUID(), ride.id(), ride.driverId(), RideStatus.PUBLISHED, "DRIVER_SUSPENDED",
				Instant.now()));
		assertThat(messages.to(hana.id())).containsExactly("BOOKING_CONFIRMED", "RIDE_CANCELLED");
		assertThat(messages.params(hana.id(), "RIDE_CANCELLED")).doesNotContainIgnoringCase("suspend");
	}

	@Test
	void aRideThatDoesNotTakePlace() throws Exception {
		Published ride = way.today(4);
		api.booked(hana, ride, 0, 4, 1);
		messages.to(hana.id());
		RideNotOperated event = new RideNotOperated(UUID.randomUUID(), ride.id(), ride.driverId(), RideStatus.PUBLISHED,
				"NOT_STARTED", Instant.now());
		publish(event);
		assertThat(messages.to(hana.id())).containsExactly("BOOKING_CONFIRMED", "RIDE_NOT_OPERATED");
		assertThat(messages.to(ride.driverId())).containsExactly("SEAT_BOOKED", "RIDE_NOT_OPERATED_DRIVER");
		assertThat(messages.params(ride.driverId(), "RIDE_NOT_OPERATED_DRIVER")).contains("NOT_STARTED");

		publish(event);
		assertThat(messages.to(ride.driverId())).as("delivered twice").hasSize(2);
		assertThat(messages.to(hana.id())).hasSize(2);
	}

	@Test
	void anAcceptedRequestIsNotConfirmedOnceMore() throws Exception {
		Published ride = way.underWay(4);
		UUID booking = api.booked(hana, ride, 2, 4, 1);
		assertThat(messages.to(ride.driverId())).containsExactly("JOIN_REQUESTED");
		assertThat(messages.to(hana.id())).isEmpty();
		way.accept(ride, booking).andExpect(status().isOk());
		assertThat(messages.to(hana.id())).containsExactly("JOIN_ACCEPTED");
		assertThat(messages.to(ride.driverId())).containsExactly("JOIN_REQUESTED");
	}

	@Test
	void aRequestThatIsDeclinedWithdrawnOrNotAnswered() throws Exception {
		Published ride = way.underWay(4);
		way.reject(ride, api.booked(hana, ride, 2, 4, 1)).andExpect(status().isOk());
		assertThat(messages.to(hana.id())).containsExactly("JOIN_DECLINED");
		assertThat(messages.params(hana.id(), "JOIN_DECLINED")).as("the driver's words").doesNotContain("bags");

		Passenger second = api.passenger();
		UUID withdrawn = api.booked(second, ride, 2, 4, 1);
		messages.to(second.id());
		api.cancel(second, withdrawn, api.token(second, withdrawn)).andExpect(status().isOk());
		assertThat(messages.to(second.id())).isEmpty();

		Passenger third = api.passenger();
		UUID unanswered = api.booked(third, ride, 2, 4, 1);
		messages.to(third.id());
		db.execute("UPDATE booking.bookings SET driver_response_expires_at = now() - ? * interval '1 second' WHERE id = ?",
				Duration.ofSeconds(1).toSeconds(), unanswered);
		expiry.run(BookingStatus.PENDING_DRIVER_APPROVAL);
		assertThat(messages.to(third.id())).containsExactly("JOIN_EXPIRED");
		assertThat(messages.to(ride.driverId())).containsOnly("JOIN_REQUESTED").hasSize(3);
	}

	@Test
	void anEventDeliveredTwiceIsOneMessage() throws Exception {
		Published ride = way.underWay(4);
		UUID booking = api.booked(hana, ride, 2, 4, 1);
		BookingDriverRejected event = new BookingDriverRejected(UUID.randomUUID(), booking, ride.id(), hana.id(),
				ride.driverId(), Instant.now());
		publish(event);
		// Two identical publications at the same moment confuse the outbox: one is then never marked as done.
		messages.to(hana.id());
		publish(event);
		assertThat(messages.to(hana.id())).isEqualTo(List.of("JOIN_DECLINED"));
	}

}
