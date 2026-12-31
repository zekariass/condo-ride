package com.condoride.api.booking.application;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import com.condoride.api.IntegrationTest;
import com.condoride.api.booking.application.BookingApi.Passenger;
import com.condoride.api.notification.StoredMessages;
import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.ride.application.PublishedRides.Published;
import org.jooq.DSLContext;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static com.condoride.api.booking.application.BookingApi.await;
import static com.condoride.api.booking.application.BookingApi.read;
import static com.condoride.api.booking.application.BookingApi.refused;
import static com.condoride.api.booking.application.OnTheWay.about;
import static com.condoride.api.booking.application.OnTheWay.board;
import static com.condoride.api.booking.application.OnTheWay.event;
import static com.condoride.api.booking.application.OnTheWay.location;
import static com.condoride.api.booking.application.OnTheWay.paid;
import static com.condoride.api.booking.application.OnTheWay.stop;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** One trip from booking to completion with the ride and booking modules as they are, nothing replaced. */
@IntegrationTest
class WholeRideTests {

	@Autowired
	MockMvc mvc;

	@Autowired
	DSLContext db;

	@Autowired
	AccessTokens tokens;

	@Autowired
	ArrivalNotices arrivals;

	@Test
	void bookBoardJoinAndComplete() throws Exception {
		BookingApi api = new BookingApi(mvc, db, tokens);
		OnTheWay way = new OnTheWay(api, null);
		Published ride = way.today(2);
		Passenger hana = api.passenger();
		Passenger missing = api.passenger();
		UUID whole = api.booked(hana, ride, 0, 4, 1);
		UUID absent = api.booked(missing, ride, 0, 2, 1);
		way.shouldHaveLeft(ride, Duration.ofMinutes(5));

		step(api, ride, "ready").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("READY_TO_DEPART"));
		refused(step(api, ride, "start"), 409, "BOOKINGS_UNRESOLVED")
			.andExpect(jsonPath("$.bookingIds.length()").value(2));

		String pin = read(api.view(hana, whole), "$.boarding.pin");
		String wrong = pin.equals("1234") ? "4321" : "1234";
		assertThat(way.results(ride,
				event(UUID.randomUUID(), "ARRIVED_AT_STOP", Instant.now().minus(Duration.ofMinutes(4)), stop(0)),
				board(whole, "PIN", wrong), board(whole, "PIN", pin),
				event("NO_SHOW", about(absent) + "," + location(0))))
			.containsExactly("APPLIED", "REJECTED CODE_INVALID", "APPLIED", "APPLIED");
		// The missing passenger's seat is free again.
		assertThat(api.seats(ride)).containsExactly(1, 1, 1, 1);

		step(api, ride, "start").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("IN_PROGRESS"));
		Passenger joining = api.passenger();
		// Nobody can say when the vehicle comes while its position is unknown.
		refused(api.quote(joining, ride, 2, 4, 1), 409, "PICKUP_NOT_REACHABLE");
		drivesAt(api, ride, 0.1);
		live(api, hana, ride).andExpect(status().isOk())
			.andExpect(jsonPath("$.position.lat").isNumber())
			.andExpect(jsonPath("$.stops[0].passed").value(true))
			.andExpect(jsonPath("$.stops[1].eta").isNotEmpty());
		refused(live(api, missing, ride), 404, "NOT_FOUND");
		refused(live(api, joining, ride), 404, "NOT_FOUND");

		UUID joined = api.booked(joining, ride, 2, 4, 1);
		assertThat(api.storedStatus(joined)).isEqualTo("PENDING_DRIVER_APPROVAL");
		way.requests(ride).andExpect(jsonPath("$.items[0].bookingId").value(joined.toString()));
		way.accept(ride, joined).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CONFIRMED"));
		refused(api.quote(api.passenger(), ride, 3, 4, 1), 409, "SEATS_UNAVAILABLE");

		// Asks for the next stop, but the vehicle leaves it before the driver has answered.
		UUID tooLate = api.booked(api.passenger(), ride, 1, 2, 1);
		assertThat(way.result(ride, event("DEPARTED_STOP", stop(1)))).isEqualTo("APPLIED");
		await(() -> api.storedStatus(tooLate).equals("EXPIRED"));
		assertThat(api.seats(ride)).containsExactly(1, 1, 2, 2);

		String qr = read(api.view(joining, joined), "$.boarding.qrPayload");
		assertThat(way.results(ride, event("ARRIVED_AT_STOP", stop(2)), board(joined, "QR", qr),
				event("DEPARTED_STOP", stop(2)), paid(whole, way.payable(whole))))
			.containsOnly("APPLIED");
		refused(way.complete(ride), 409, "BOOKINGS_UNRESOLVED")
			.andExpect(jsonPath("$.bookingIds[0]").value(joined.toString()));
		assertThat(way.results(ride, paid(joined, way.payable(joined)), event("DROPPED_OFF", about(joined))))
			.containsOnly("APPLIED");
		way.complete(ride)
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("COMPLETED"))
			.andExpect(jsonPath("$.passengers").value(2))
			.andExpect(jsonPath("$.noShows").value(1))
			.andExpect(jsonPath("$.earnings.cashFares.amountMinor").value(way.payable(whole) + way.payable(joined)));

		assertThat(api.storedStatus(whole)).isEqualTo("COMPLETED");
		assertThat(db.fetchValue("SELECT count(*) FROM ride.ride_positions WHERE ride_id = ?", ride.id()))
			.isEqualTo(0L);
		live(api, hana, ride).andExpect(jsonPath("$.position").doesNotExist());
	}

	/** From the positions of the driver's phone to the message, by way of the estimate. */
	@Test
	void whoWaitsHearsThatTheDriverIsArriving() throws Exception {
		BookingApi api = new BookingApi(mvc, db, tokens);
		OnTheWay way = new OnTheWay(api, null);
		StoredMessages messages = new StoredMessages(db);
		Published ride = way.today(2);
		Passenger hana = api.passenger();
		UUID booking = api.booked(hana, ride, 1, 4, 1);
		way.shouldHaveLeft(ride, Duration.ofMinutes(5));
		db.execute("UPDATE booking.bookings SET confirmed_at = now() - interval '1 day' WHERE id = ?", booking);
		step(api, ride, "ready").andExpect(status().isOk());
		step(api, ride, "start").andExpect(status().isOk());
		arrivals.run();
		drivesAt(api, ride, -2);
		arrivals.run();
		assertThat(messages.to(hana.id())).doesNotContain("DRIVER_ARRIVING");

		// The road network is asked again only after a while.
		db.execute("UPDATE ride.ride_positions SET legs_requested_at = legs_requested_at - interval '1 minute' "
				+ "WHERE ride_id = ?", ride.id());
		drivesAt(api, ride, 0.95);
		arrivals.run();
		arrivals.run();
		assertThat(messages.to(hana.id())).containsOnlyOnce("DRIVER_ARRIVING").doesNotContain("DRIVER_HERE");
	}

	private static ResultActions step(BookingApi api, Published ride, String step) throws Exception {
		return api.send(OnTheWay.driver(ride), post("/v1/driver/rides/" + ride.id() + "/" + step)
			.header("Idempotency-Key", UUID.randomUUID().toString()), "{}");
	}

	/** @param stops how far along the route: 0.5 is halfway between the first two stops */
	private static void drivesAt(BookingApi api, Published ride, double stops) throws Exception {
		api.send(OnTheWay.driver(ride), post("/v1/driver/locations"), """
				{"rideId":"%s","points":[{"lat":9.01,"lng":%s,"recordedAt":"%s"}]}""".formatted(ride.id(),
				38.7 + stops * 0.02, Instant.now()))
			.andExpect(status().isNoContent());
	}

	private static ResultActions live(BookingApi api, Passenger passenger, Published ride) throws Exception {
		return api.send(passenger, get("/v1/rides/" + ride.id() + "/live"), "");
	}

}
