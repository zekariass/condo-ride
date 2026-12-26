package com.condoride.api.booking.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;

import com.condoride.api.IntegrationTest;
import com.condoride.api.booking.application.BookingApi.Passenger;
import com.condoride.api.booking.application.BookingEvents.PassengerDroppedOff;
import com.condoride.api.booking.application.BookingEvents.PassengerNoShow;
import com.condoride.api.booking.application.RepeatApi.Schedule;
import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.notification.StoredMessages;
import com.condoride.api.ride.application.PublishedRides.Published;
import com.condoride.api.ride.application.RideFixtures;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

import static com.condoride.api.booking.application.BookingApi.outcome;
import static com.condoride.api.booking.application.BookingApi.read;
import static com.condoride.api.booking.application.BookingApi.refused;
import static com.condoride.api.booking.application.BookingApi.together;
import static com.condoride.api.booking.application.RepeatApi.EVERY_DAY;
import static com.condoride.api.booking.application.RepeatApi.FIRST;
import static com.condoride.api.booking.application.RepeatApi.request;
import static com.condoride.api.booking.application.RepeatApi.states;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Repeating seat bookings (API specification §3.14, technical design §10.4, AC-09, AC-33). */
@IntegrationTest
class RepeatingBookingTests {

	private static final String PAUSE = "{\"status\":\"PAUSED\"}";

	private static final String RESUME = "{\"status\":\"ACTIVE\"}";

	private static final String END = "{\"status\":\"ENDED\"}";

	@Autowired
	MockMvc mvc;

	@Autowired
	DSLContext db;

	@Autowired
	AccessTokens tokens;

	@Autowired
	RepeatRound round;

	@Autowired
	ApplicationEventPublisher events;

	@Autowired
	TransactionTemplate tx;

	private RepeatApi api;

	private StoredMessages messages;

	private Passenger hana;

	private Passenger other;

	@BeforeEach
	void setUp() {
		api = new RepeatApi(mvc, db, tokens);
		messages = new StoredMessages(db);
		hana = api.bookings.passenger();
		other = api.bookings.passenger();
	}

	private void publish(Object event) {
		tx.executeWithoutResult(status -> events.publishEvent(event));
	}

	private static int only(int day) {
		return 1 << (FIRST.plusDays(day).getDayOfWeek().getValue() - 1);
	}

	// ------------------------------------------------------------------------------------------------ preview and create

	@Test
	void aPreviewShowsEveryDayAndReservesNothing() throws Exception {
		Schedule schedule = api.schedule(3, 3);
		api.fill(schedule, 1, other, 3);
		Published first = api.ride(schedule, 0);
		UUID byHand = api.bookings.booked(hana, api.ride(schedule, 2), 0, 4, 1);
		var preview = api.preview(hana, schedule, first.id(), 2, only(0)).andExpect(status().isOk())
			.andExpect(jsonPath("$.scheduleId").value(schedule.id().toString()))
			.andExpect(jsonPath("$.scheduleDays").value(EVERY_DAY))
			.andExpect(jsonPath("$.daysOfWeek").value(only(0)))
			.andExpect(jsonPath("$.departureTime").value("07:00"))
			.andExpect(jsonPath("$.pickup.time").value("07:00"))
			.andExpect(jsonPath("$.dropoff.time").value("07:40"))
			.andExpect(jsonPath("$.validUntil").value(FIRST.plusDays(2).toString()))
			.andExpect(jsonPath("$.vehicle.plate").doesNotExist())
			.andExpect(jsonPath("$.days[0].date").value(FIRST.toString()))
			.andExpect(jsonPath("$.days[2].byHand").value(true))
			.andExpect(jsonPath("$.days[2].freeToCancel").value(false))
			.andExpect(jsonPath("$.days[2].bookingId").value(byHand.toString()))
			.andExpect(jsonPath("$.days[2].bookingCode").isNotEmpty());
		assertThat(states(preview)).containsExactly("OPEN", "MISSED FULL", "BOOKED");
		long quoted = BookingApi.<Number>read(api.bookings.quote(other, first, 0, 4, 2), "$.payable.amountMinor").longValue();
		preview.andExpect(jsonPath("$.payablePerDay.amountMinor").value((int) quoted));
		assertThat(api.bookings.seats(first)).containsOnly(0);
	}

	/** Rides published before the driver changed the time keep theirs; what is agreed to is the schedule's. */
	@Test
	void afterATimeChangeThePreviewHasTheNewTimeAndOlderRidesAreMissed() throws Exception {
		Schedule schedule = api.schedule(2, 3);
		api.change(schedule, "{\"departureTime\":\"08:15\",\"validUntil\":\"%s\"}".formatted(FIRST.plusDays(2)));
		var preview = api.preview(hana, schedule, api.ride(schedule, 0).id(), 1, null).andExpect(status().isOk())
			.andExpect(jsonPath("$.departureTime").value("08:15"))
			.andExpect(jsonPath("$.pickup.time").value("08:15"))
			.andExpect(jsonPath("$.dropoff.time").value("08:55"));
		assertThat(states(preview)).containsExactly("MISSED OTHER_TIME", "MISSED OTHER_TIME", "OPEN");
		long payable = BookingApi.<Number>read(preview, "$.payablePerDay.amountMinor").longValue();
		refused(api.create(hana, request(schedule, 1, EVERY_DAY, "07:00", payable)), 409, "QUOTE_CHANGED");
		var created = api.create(hana, request(schedule, 1, EVERY_DAY, "08:15", payable));
		assertThat(states(created)).containsExactly("MISSED OTHER_TIME", "MISSED OTHER_TIME", "BOOKED");
		UUID id = UUID.fromString(read(created, "$.id"));
		round.tend(id);
		api.view(hana, id).andExpect(jsonPath("$.status").value("ACTIVE"));
	}

	/** Also for days that are booked only afterwards, and not for the days before it or another booking. */
	@Test
	void theWalkOfOneDayHoldsForTheLaterOnes() throws Exception {
		Schedule schedule = api.schedule(4, 3);
		Schedule another = api.schedule(1, 3);
		UUID id = api.repeated(hana, schedule, EVERY_DAY);
		List<UUID> days = api.booked(id);
		UUID byHand = api.bookings.booked(other, api.ride(another, 0), 0, 4, 1);
		assertThat(walks(id)).containsExactly(10, 10, 10, 10);
		api.cancel(hana, days.get(3));
		walk(hana, days.get(1), "25");
		assertThat(walks(id)).containsExactly(10, 25, 25);

		api.extend(schedule, 5);
		round.tend(id);
		assertThat(walks(id)).containsExactly(10, 25, 25, 25);
		walk(hana, days.get(2), "null");
		api.extend(schedule, 6);
		round.tend(id);
		assertThat(walks(id)).containsExactly(10, 25, null, null, null);
		assertThat(db.resultQuery("SELECT walk_minutes FROM booking.bookings WHERE id = ?", byHand)
			.fetchOne(0, Integer.class)).isEqualTo(10);
	}

	private void walk(Passenger passenger, UUID bookingId, String minutes) throws Exception {
		api.bookings.send(passenger, put("/v1/bookings/" + bookingId + "/leave-reminder"),
				"{\"walkMinutes\":%s}".formatted(minutes))
			.andExpect(status().isOk());
	}

	/** Of its bookings to come, soonest first. */
	private List<Integer> walks(UUID id) {
		return db.resultQuery("SELECT walk_minutes FROM booking.bookings WHERE recurring_seat_booking_id = ? "
				+ "AND status = 'CONFIRMED' ORDER BY pickup_at", id).fetch(0, Integer.class);
	}

	@Test
	void everyDayGetsABookingOfItsOwn() throws Exception {
		Schedule schedule = api.schedule(3, 3);
		long price = api.price(hana, schedule, 1);
		var created = api.create(hana, request(schedule, 1, EVERY_DAY, "07:00", price)).andExpect(status().isCreated())
			.andExpect(jsonPath("$.validUntil").doesNotExist())
			.andExpect(jsonPath("$.scheduleValidUntil").value(FIRST.plusDays(2).toString()))
			.andExpect(header().string("ETag", "\"0\""))
			.andExpect(jsonPath("$.status").value("ACTIVE"))
			.andExpect(jsonPath("$.departureTime").value("07:00"))
			.andExpect(jsonPath("$.dropoff.time").value("07:40"))
			.andExpect(jsonPath("$.agreedPayable.amountMinor").value((int) price))
			.andExpect(jsonPath("$.proposal").doesNotExist())
			.andExpect(jsonPath("$.vehicle.plate").isNotEmpty())
			.andExpect(jsonPath("$.days[0].freeToCancel").value(true))
			.andExpect(jsonPath("$.days[0].byHand").doesNotExist())
			.andExpect(jsonPath("$.days[0].payable.amountMinor").value((int) price));
		assertThat(states(created)).containsExactly("BOOKED", "BOOKED", "BOOKED");
		UUID id = UUID.fromString(read(created, "$.id"));
		List<UUID> booked = api.booked(id);
		assertThat(booked).hasSize(3);
		created.andExpect(jsonPath("$.days[1].bookingId").value(booked.get(1).toString()));
		assertThat(db.resultQuery("SELECT DISTINCT source FROM booking.bookings WHERE recurring_seat_booking_id = ?", id)
			.fetch(0, String.class)).containsExactly("RECURRING");
		for (int day = 0; day < 3; day++) {
			assertThat(api.bookings.seats(api.ride(schedule, day))).containsOnly(1);
		}
		api.bookings.view(hana, booked.getFirst()).andExpect(jsonPath("$.recurringBookingId").value(id.toString()))
			.andExpect(jsonPath("$.repeatable").value(false))
			.andExpect(jsonPath("$.boarding.pin").isNotEmpty());
		assertThat(messages.to(hana.id())).as("one message for three days").containsExactly("REPEAT_STARTED");
		assertThat(messages.target(hana.id(), "REPEAT_STARTED")).isEqualTo("RECURRING_BOOKING " + id);
		assertThat(messages.params(hana.id(), "REPEAT_STARTED")).contains("\"count\": 3");
		assertThat(messages.to(schedule.driver().id())).containsExactly("REPEAT_SEAT_BOOKED");
		assertThat(round.tend(id)).as("a round repeats nothing").isZero();
		assertThat(api.booked(id)).isEqualTo(booked);
	}

	@Test
	void whatCannotBeRepeated() throws Exception {
		Schedule schedule = api.schedule(2, 3);
		Published ride = api.ride(schedule, 0);
		Passenger driver = new Passenger(schedule.driver().id(), schedule.driver().bearer());
		refused(api.preview(driver, schedule, ride.id(), 1, null), 409, "RIDE_NOT_BOOKABLE");
		refused(api.preview(hana, schedule, UUID.randomUUID(), 1, null), 404, "NOT_FOUND");
		Published single = api.bookings.rides.publish(RideFixtures.morning(3), 3);
		refused(api.preview(hana, schedule, single.id(), 1, null), 409, "INVALID_STATE");
		int missing = EVERY_DAY & ~(only(0));
		api.change(schedule, "{\"daysOfWeek\":[%d]}".formatted(FIRST.getDayOfWeek().getValue()));
		refused(api.preview(hana, schedule, ride.id(), 1, missing), 400, "VALIDATION_FAILED");

		long price = api.price(hana, schedule, 1);
		String valid = request(schedule, 1, EVERY_DAY, "07:00", price);
		refused(api.create(driver, valid), 409, "RIDE_NOT_BOOKABLE");
		refused(api.create(hana, request(schedule, 1, EVERY_DAY, "07:05", price)), 409, "QUOTE_CHANGED");
		refused(api.create(hana, request(schedule, 1, EVERY_DAY, "07:00", price - 1)), 409, "QUOTE_CHANGED");
		refused(api.create(hana, request(schedule, 1, missing, "07:00", price)), 400, "VALIDATION_FAILED");
		refused(api.create(hana, valid.replace("CASH", "WALLET")), 409, "PAYMENT_METHOD_NOT_ALLOWED");
		refused(api.create(hana, valid.replace(schedule.route().places().get(4).toString(), UUID.randomUUID().toString())),
				409, "INVALID_STOPS");
		assertThat(api.bookings.seats(ride)).containsOnly(0);

		api.create(hana, valid).andExpect(status().isCreated()).andExpect(jsonPath("$.daysOfWeek").value(only(0)));
		String id = read(api.list(hana), "$[0].id");
		refused(api.create(hana, valid), 409, "ALREADY_REPEATED").andExpect(jsonPath("$.recurringBookingId").value(id));
		refused(api.preview(hana, schedule, ride.id(), 1, null), 409, "ALREADY_REPEATED")
			.andExpect(jsonPath("$.recurringBookingId").value(id));
	}

	@Test
	void theSameKeyCreatesOnce() throws Exception {
		Schedule schedule = api.schedule(2, 3);
		String json = request(schedule, 1, EVERY_DAY, "07:00", api.price(hana, schedule, 1));
		String key = UUID.randomUUID().toString();
		String id = read(api.create(hana, json, key).andExpect(status().isCreated()), "$.id");
		api.create(hana, json, key).andExpect(status().isCreated()).andExpect(jsonPath("$.id").value(id));
		assertThat(api.bookings.seats(api.ride(schedule, 0))).containsOnly(1);
	}

	@Test
	void somebodyElsesIsNotFound() throws Exception {
		Schedule schedule = api.schedule(2, 3);
		UUID id = api.repeated(hana, schedule, EVERY_DAY);
		refused(api.view(other, id), 404, "NOT_FOUND");
		refused(api.patched(other, id, END), 404, "NOT_FOUND");
		refused(api.skip(other, id, FIRST), 404, "NOT_FOUND");
		refused(api.unskip(other, id, FIRST), 404, "NOT_FOUND");
		api.list(other).andExpect(jsonPath("$.length()").value(0));
		assertThat(api.booked(id)).hasSize(2);
	}

	// ------------------------------------------------------------------------------------------------ days

	/** AC-09: one booking for every ride, also for rides published later, and a skip concerns its day only. */
	@Test
	void ridesPublishedLaterAreBookedAndASkipConcernsOneDay() throws Exception {
		Schedule schedule = api.schedule(2, 3);
		UUID id = api.repeated(hana, schedule, EVERY_DAY);
		api.skip(hana, id, FIRST.plusDays(3)).andExpect(status().isOk());
		api.extend(schedule, 5);
		messages.to(hana.id());
		assertThat(api.states(hana, id)).containsExactly("BOOKED", "BOOKED", "BOOKED", "SKIPPED", "BOOKED");
		assertThat(messages.to(hana.id())).as("booked as agreed").containsExactly("REPEAT_STARTED");

		assertThat(states(api.skip(hana, id, FIRST.plusDays(1)))).containsExactly("BOOKED", "SKIPPED", "BOOKED", "SKIPPED",
				"BOOKED");
		round.tend(id);
		assertThat(api.bookings.seats(api.ride(schedule, 1))).containsOnly(0);
		assertThat(messages.to(schedule.driver().id())).containsExactly("REPEAT_SEAT_BOOKED", "SEAT_CANCELLED");
		assertThat(states(api.skip(hana, id, FIRST.plusDays(1)))).as("again").contains("SKIPPED");

		assertThat(states(api.unskip(hana, id, FIRST.plusDays(1)))).containsExactly("BOOKED", "BOOKED", "BOOKED", "SKIPPED",
				"BOOKED");
		assertThat(messages.to(hana.id())).containsExactly("REPEAT_STARTED", "BOOKING_CONFIRMED");
		refused(api.skip(hana, id, RideFixtures.today().minusDays(1)), 400, "VALIDATION_FAILED");
		refused(api.skip(hana, id, FIRST.plusYears(2)), 400, "VALIDATION_FAILED");
		refused(api.skip(hana, id, "tomorrow"), 400, "MALFORMED_REQUEST");
	}

	@Test
	void cancellingADaysBookingLeavesThatDayOut() throws Exception {
		Schedule schedule = api.schedule(2, 3);
		UUID id = api.repeated(hana, schedule, EVERY_DAY);
		api.cancel(hana, api.booked(id).getFirst());
		assertThat(round.tend(id)).isZero();
		assertThat(api.states(hana, id)).containsExactly("SKIPPED", "BOOKED");
	}

	@Test
	void aFullDayIsToldOnceAndBookedWhenASeatIsFree() throws Exception {
		Schedule schedule = api.schedule(2, 3);
		UUID id = api.repeated(hana, schedule, EVERY_DAY);
		// Two more rides, both full before the round looks at them: nobody else can be quicker than the listener.
		api.patched(hana, id, PAUSE).andExpect(status().isOk());
		api.extend(schedule, 4);
		messages.to(hana.id());
		UUID taken = api.fill(schedule, 2, other, 3);
		api.fill(schedule, 3, other, 3);
		db.execute("UPDATE booking.recurring_seat_bookings SET status = 'ACTIVE', pause_reason = NULL WHERE id = ?", id);
		round.tend(id);
		assertThat(api.states(hana, id)).containsExactly("BOOKED", "BOOKED", "MISSED FULL", "MISSED FULL");
		assertThat(messages.to(hana.id())).containsExactly("REPEAT_STARTED", "REPEAT_DAYS_MISSED");
		assertThat(messages.params(hana.id(), "REPEAT_DAYS_MISSED")).contains("\"count\": 2");
		round.tend(id);
		assertThat(messages.to(hana.id())).as("told once").hasSize(2);

		api.cancel(other, taken);
		assertThat(round.tend(id)).isEqualTo(1);
		assertThat(api.states(hana, id)).containsExactly("BOOKED", "BOOKED", "BOOKED", "MISSED FULL");
		assertThat(messages.to(hana.id())).containsExactly("REPEAT_STARTED", "REPEAT_DAYS_MISSED", "BOOKING_CONFIRMED");
	}

	@Test
	void noDayFreeIsNoError() throws Exception {
		Schedule schedule = api.schedule(1, 3);
		api.fill(schedule, 0, other, 3);
		UUID id = api.repeated(hana, schedule, EVERY_DAY);
		assertThat(api.states(hana, id)).containsExactly("MISSED FULL");
		round.tend(id);
		assertThat(messages.to(hana.id())).as("the answer showed the missed day").containsExactly("REPEAT_STARTED");
		assertThat(messages.params(hana.id(), "REPEAT_STARTED")).contains("\"count\": 0");
		assertThat(messages.to(schedule.driver().id())).containsExactly("SEAT_BOOKED");
	}

	@Test
	void anotherBookingAtThatTimeAndADriverWhoMayNotTakeCash() throws Exception {
		Schedule schedule = api.schedule(2, 3);
		api.bookings.booked(hana, api.bookings.rides.publish(RideFixtures.addis(FIRST, "07:10"), 3), 0, 4, 1);
		UUID id = api.repeated(hana, schedule, EVERY_DAY);
		assertThat(api.states(hana, id)).containsExactly("MISSED OVERLAPPING_BOOKING", "BOOKED");
		api.bookings.restrict(schedule.driver().id());
		assertThat(states(api.preview(other, schedule, api.ride(schedule, 0).id(), 1, null)))
			.containsOnly("MISSED CASH_NOT_AVAILABLE");
	}

	/** A day the passenger booked by hand counts, but belongs to nobody but them. */
	@Test
	void aDayBookedByHandIsNeverCancelledWithTheOthers() throws Exception {
		Schedule schedule = api.schedule(3, 3);
		UUID byHand = api.bookings.booked(hana, api.ride(schedule, 1), 0, 2, 1);
		UUID id = api.repeated(hana, schedule, EVERY_DAY);
		assertThat(api.booked(id)).hasSize(2);
		api.view(hana, id).andExpect(jsonPath("$.days[1].state").value("BOOKED"))
			.andExpect(jsonPath("$.days[1].bookingId").value(byHand.toString()))
			.andExpect(jsonPath("$.days[1].byHand").value(true))
			.andExpect(jsonPath("$.days[1].freeToCancel").value(false));
		refused(api.skip(hana, id, FIRST.plusDays(1)), 409, "INVALID_STATE");
		api.patched(hana, id, PAUSE).andExpect(jsonPath("$.days.length()").value(1))
			.andExpect(jsonPath("$.days[0].bookingId").value(byHand.toString()));
		api.patched(hana, id, END).andExpect(status().isOk());
		assertThat(api.bookings.storedStatus(byHand)).isEqualTo("CONFIRMED");
	}

	// ------------------------------------------------------------------------------------------------ pause, resume, end

	@Test
	void pausingReleasesWhatIsFreeAndKeepsTheLateDay() throws Exception {
		Schedule schedule = api.schedule(3, 3);
		UUID id = api.repeated(hana, schedule, EVERY_DAY);
		UUID late = api.booked(id).getFirst();
		api.late(late);
		refused(api.skip(hana, id, FIRST), 409, "INVALID_STATE");
		api.view(hana, id).andExpect(jsonPath("$.days[0].freeToCancel").value(false))
			.andExpect(jsonPath("$.days[1].freeToCancel").value(true));
		api.patched(hana, id, PAUSE).andExpect(status().isOk())
			.andExpect(header().string("ETag", "\"1\""))
			.andExpect(jsonPath("$.status").value("PAUSED"))
			.andExpect(jsonPath("$.pauseReason").value("PASSENGER"))
			.andExpect(jsonPath("$.proposal").doesNotExist())
			.andExpect(jsonPath("$.days.length()").value(1))
			.andExpect(jsonPath("$.days[0].bookingId").value(late.toString()));
		assertThat(api.booked(id)).containsExactly(late);
		assertThat(messages.to(schedule.driver().id())).as("one message for two days")
			.containsExactly("REPEAT_SEAT_BOOKED", "REPEAT_SEAT_ENDED");
		assertThat(messages.params(schedule.driver().id(), "REPEAT_SEAT_ENDED")).contains("\"count\": 2");
		assertThat(round.tend(id)).isZero();

		refused(api.patched(hana, id, RESUME, 0), 412, "PRECONDITION_FAILED");
		assertThat(states(api.patched(hana, id, RESUME, 1))).containsExactly("BOOKED", "BOOKED", "BOOKED");
		assertThat(api.booked(id)).hasSize(3).startsWith(late);
	}

	@Test
	void endingIsFinalAndTheScheduleCanBeRepeatedAgain() throws Exception {
		Schedule schedule = api.schedule(2, 3);
		UUID id = api.repeated(hana, schedule, EVERY_DAY);
		UUID late = api.booked(id).getFirst();
		api.late(late);
		api.patched(hana, id, END).andExpect(jsonPath("$.endReason").value("PASSENGER"))
			.andExpect(jsonPath("$.days.length()").value(1));
		refused(api.patched(hana, id, RESUME), 409, "INVALID_STATE");
		refused(api.skip(hana, id, FIRST), 409, "INVALID_STATE");
		api.list(hana).andExpect(jsonPath("$.length()").value(0));
		assertThat(messages.to(hana.id())).containsExactly("REPEAT_STARTED");
		UUID next = api.repeated(hana, schedule, EVERY_DAY);
		assertThat(api.states(hana, next)).containsExactly("BOOKED", "BOOKED");
		api.view(hana, id).andExpect(jsonPath("$.days.length()").value(1));
		api.view(hana, next).andExpect(jsonPath("$.days[0].byHand").value(true));
	}

	@Test
	void daysTakenOutAndAnEarlierEndAreReleased() throws Exception {
		Schedule schedule = api.schedule(4, 3);
		UUID id = api.repeated(hana, schedule, EVERY_DAY);
		assertThat(states(api.patched(hana, id, "{\"daysOfWeek\":%d}".formatted(EVERY_DAY & ~only(1)))))
			.containsExactly("BOOKED", "BOOKED", "BOOKED");
		assertThat(api.bookings.seats(api.ride(schedule, 1))).containsOnly(0);
		api.patched(hana, id, "{\"validUntil\":\"%s\"}".formatted(FIRST.plusDays(2)))
			.andExpect(jsonPath("$.days.length()").value(2));
		api.patched(hana, id, "{\"validUntil\":null,\"daysOfWeek\":127}").andExpect(jsonPath("$.validUntil").doesNotExist())
			.andExpect(jsonPath("$.days.length()").value(4));
		assertThat(api.booked(id)).hasSize(4);
		refused(api.patched(hana, id, "{\"validUntil\":\"2020-01-01\"}"), 400, "VALIDATION_FAILED");
		refused(api.patched(hana, id, "{\"validUntil\":\"soon\"}"), 400, "VALIDATION_FAILED");
		refused(api.patched(hana, id, "{\"status\":\"PAUSED\",\"agreedDepartureTime\":\"07:00\"}"), 400,
				"VALIDATION_FAILED");
	}

	// ------------------------------------------------------------------------------------------------ only as agreed

	@Test
	void anotherTimePausesAndNeedsANewAgreement() throws Exception {
		Schedule schedule = api.schedule(2, 3);
		UUID id = api.repeated(hana, schedule, EVERY_DAY);
		api.change(schedule, "{\"departureTime\":\"08:15\",\"validUntil\":\"%s\"}".formatted(FIRST.plusDays(3)));
		assertThat(messages.to(hana.id())).as("asked once").containsExactly("REPEAT_STARTED", "REPEAT_PAUSED_CHANGED");
		var paused = api.view(hana, id).andExpect(jsonPath("$.status").value("PAUSED"))
			.andExpect(jsonPath("$.pauseReason").value("TIME_CHANGED"))
			.andExpect(jsonPath("$.departureTime").value("07:00"))
			.andExpect(jsonPath("$.pickup.time").value("07:00"))
			.andExpect(jsonPath("$.proposal.departureTime").value("08:15"))
			.andExpect(jsonPath("$.proposal.pickupTime").value("08:15"))
			.andExpect(jsonPath("$.proposal.dropoffTime").value("08:55"));
		assertThat(states(paused)).as("booked as agreed, and stay").containsExactly("BOOKED", "BOOKED");
		assertThat(api.bookings.seats(api.ride(schedule, 2))).containsOnly(0);
		long payable = BookingApi.<Number>read(paused, "$.proposal.payablePerDay.amountMinor").longValue();

		refused(api.patched(hana, id, RESUME), 409, "QUOTE_CHANGED");
		String agreed = "{\"status\":\"ACTIVE\",\"agreedDepartureTime\":\"%s\",\"agreedPayable\":{\"amountMinor\":%d,"
				+ "\"currency\":\"ETB\"}}";
		refused(api.patched(hana, id, agreed.formatted("07:00", payable)), 409, "QUOTE_CHANGED");
		refused(api.patched(hana, id, agreed.formatted("08:15", payable - 1)), 409, "QUOTE_CHANGED");
		var resumed = api.patched(hana, id, agreed.formatted("08:15", payable))
			.andExpect(jsonPath("$.departureTime").value("08:15"));
		assertThat(states(resumed)).containsExactly("BOOKED", "BOOKED", "BOOKED", "BOOKED");
	}

	@Test
	void aHigherPricePausesOnceAndKeepsWhatIsBooked() throws Exception {
		Schedule schedule = api.schedule(2, 3);
		UUID id = api.repeated(hana, schedule, EVERY_DAY);
		db.execute("UPDATE booking.recurring_seat_bookings SET agreed_payable_minor = 1 WHERE id = ?", id);
		api.extend(schedule, 4);
		assertThat(messages.to(hana.id())).containsExactly("REPEAT_STARTED", "REPEAT_PAUSED_CHANGED");
		assertThat(messages.params(hana.id(), "REPEAT_PAUSED_CHANGED")).contains("FARE_CHANGED");
		api.view(hana, id).andExpect(jsonPath("$.pauseReason").value("FARE_CHANGED"))
			.andExpect(jsonPath("$.agreedPayable.amountMinor").value(1));
		assertThat(api.booked(id)).hasSize(2);
		// Pausing it oneself does not make the higher price acceptable; the proposal says why.
		api.patched(hana, id, PAUSE).andExpect(jsonPath("$.pauseReason").value("PASSENGER"))
			.andExpect(jsonPath("$.proposal.payablePerDay.amountMinor").isNumber());
		refused(api.patched(hana, id, RESUME), 409, "QUOTE_CHANGED");
	}

	// ------------------------------------------------------------------------------------------------ no-shows and the driver

	@Test
	void missedRidesInARowPause() throws Exception {
		Schedule schedule = api.schedule(4, 3);
		UUID id = api.repeated(hana, schedule, EVERY_DAY);
		List<UUID> booked = api.booked(id);
		PassengerNoShow first = noShow(schedule, 0, booked);
		publish(first);
		assertThat(noShows(id)).isEqualTo(1);
		// Not at the same moment: Modulith tells equal events that are under way apart by nothing, and forgets one.
		publish(first);
		assertThat(noShows(id)).as("delivered twice").isEqualTo(1);
		publish(new PassengerDroppedOff(UUID.randomUUID(), booked.get(1), api.ride(schedule, 1).id(), hana.id(), 1,
				Instant.now(), Instant.now()));
		assertThat(noShows(id)).as("in a row").isZero();
		publish(noShow(schedule, 0, booked));
		assertThat(noShows(id)).isEqualTo(1);
		db.execute("UPDATE booking.bookings SET status = 'NO_SHOW' WHERE id = ?", booked.get(1));
		publish(noShow(schedule, 1, booked));
		assertThat(messages.to(hana.id())).containsExactly("REPEAT_STARTED", "REPEAT_PAUSED_NO_SHOWS");
		api.view(hana, id).andExpect(jsonPath("$.pauseReason").value("NO_SHOWS"))
			.andExpect(jsonPath("$.days.length()").value(0));
		assertThat(api.booked(id)).isEmpty();
		api.bookings.view(hana, booked.get(3)).andExpect(jsonPath("$.cancelledBy").value("SYSTEM"))
			.andExpect(jsonPath("$.cancelReason").value("REPEAT_PAUSED"));
		assertThat(messages.to(schedule.driver().id())).containsExactly("REPEAT_SEAT_BOOKED", "REPEAT_SEAT_ENDED");
		api.patched(hana, id, RESUME).andExpect(jsonPath("$.status").value("ACTIVE"));
		assertThat(noShows(id)).isZero();
	}

	private PassengerNoShow noShow(Schedule schedule, int day, List<UUID> booked) {
		return new PassengerNoShow(UUID.randomUUID(), booked.get(day), api.ride(schedule, day).id(), hana.id(), 1, false,
				Instant.now(), Instant.now());
	}

	private int noShows(UUID id) throws InterruptedException {
		messages.to(hana.id());
		return db.resultQuery("SELECT consecutive_no_shows FROM booking.recurring_seat_bookings WHERE id = ?", id)
			.fetchOne(0, Integer.class);
	}

	@Test
	void theDriverEndsTheSchedule() throws Exception {
		Schedule schedule = api.schedule(2, 3);
		UUID id = api.repeated(hana, schedule, EVERY_DAY);
		api.change(schedule, END);
		assertThat(messages.to(hana.id())).startsWith("REPEAT_STARTED").contains("REPEAT_ENDED");
		assertThat(messages.params(hana.id(), "REPEAT_ENDED")).contains("REPEAT_DRIVER");
		api.view(hana, id).andExpect(jsonPath("$.status").value("ENDED")).andExpect(jsonPath("$.endReason").value("DRIVER"));
		long before = messages.to(hana.id()).size();
		round.tend(id);
		assertThat(messages.to(hana.id())).hasSize((int) before);
	}

	@Test
	void theLastDayIsOver() throws Exception {
		Schedule schedule = api.schedule(1, 3);
		UUID id = api.repeated(hana, schedule, EVERY_DAY);
		db.execute("UPDATE booking.recurring_seat_bookings SET valid_from = '2020-01-01', valid_until = '2020-02-01' "
				+ "WHERE id = ?", id);
		round.run();
		api.view(hana, id).andExpect(jsonPath("$.endReason").value("EXPIRED"));
		assertThat(messages.to(hana.id())).containsExactly("REPEAT_STARTED", "REPEAT_ENDED");
	}

	// ------------------------------------------------------------------------------------------------ at the same moment

	/** A seat becomes free, the round takes it, and the passenger pauses: in the end nothing is booked. */
	@RepeatedTest(5)
	void nothingStaysBookedForAPausedOne() throws Exception {
		Schedule schedule = api.schedule(4, 3);
		UUID id = emptied(schedule);
		List<Callable<String>> tasks = List.of(() -> outcome(api.patched(hana, id, PAUSE)), () -> tended(id),
				() -> tended(id));
		assertThat(together(tasks)).startsWith("200");
		assertThat(api.booked(id)).isEmpty();
		assertThat(states(api.view(hana, id))).isEmpty();
		for (int day = 0; day < 4; day++) {
			assertThat(api.bookings.seats(api.ride(schedule, day))).containsOnly(0);
		}
	}

	@RepeatedTest(5)
	void nothingStaysBookedForASkippedDayNorForAnEndedOne() throws Exception {
		Schedule schedule = api.schedule(3, 3);
		UUID id = emptied(schedule);
		assertThat(together(List.<Callable<String>>of(() -> outcome(api.skip(hana, id, FIRST)), () -> tended(id),
				() -> outcome(api.skip(hana, id, FIRST.plusDays(2))), () -> tended(id))))
			.containsExactly("200", "tended", "200", "tended");
		assertThat(api.states(hana, id)).containsExactly("SKIPPED", "BOOKED", "SKIPPED");
		assertThat(api.bookings.seats(api.ride(schedule, 0))).containsOnly(0);
		assertThat(api.bookings.seats(api.ride(schedule, 1))).as("both rounds booked it once").containsOnly(1);

		assertThat(together(List.<Callable<String>>of(() -> outcome(api.patched(hana, id, END)), () -> tended(id))))
			.startsWith("200");
		assertThat(api.booked(id)).isEmpty();
	}

	@RepeatedTest(5)
	void aCancelledDayIsNotBookedAgainByARoundAtThatMoment() throws Exception {
		Schedule schedule = api.schedule(1, 3);
		UUID id = api.repeated(hana, schedule, EVERY_DAY);
		UUID booking = api.booked(id).getFirst();
		String token = api.bookings.token(hana, booking);
		assertThat(together(List.<Callable<String>>of(() -> outcome(api.bookings.cancel(hana, booking, token)),
				() -> tended(id), () -> tended(id)))).startsWith("200");
		assertThat(api.booked(id)).isEmpty();
		assertThat(api.bookings.seats(api.ride(schedule, 0))).containsOnly(0);
	}

	@RepeatedTest(3)
	void onePassengerRepeatsAScheduleOnce() throws Exception {
		Schedule schedule = api.schedule(2, 3);
		String json = request(schedule, 1, EVERY_DAY, "07:00", api.price(hana, schedule, 1));
		Callable<String> create = () -> outcome(api.create(hana, json));
		assertThat(together(List.of(create, create, create))).containsOnlyOnce("201")
			.containsOnly("201", "409 ALREADY_REPEATED");
		assertThat(api.bookings.seats(api.ride(schedule, 0))).containsOnly(1);
	}

	@Test
	void theLastSeatsAreTakenOnceAndByWhoBeganFirst() throws Exception {
		Schedule schedule = api.schedule(1, 1);
		Passenger third = api.bookings.passenger();
		UUID first = api.repeated(hana, schedule, EVERY_DAY);
		UUID second = api.repeated(other, schedule, EVERY_DAY);
		UUID last = api.repeated(third, schedule, EVERY_DAY);
		api.extend(schedule, 5);
		messages.to(hana.id());
		assertThat(api.booked(first)).hasSize(5);
		assertThat(api.booked(second)).isEmpty();
		assertThat(api.booked(last)).isEmpty();

		assertThat(together(List.<Callable<String>>of(() -> outcome(api.patched(hana, first, END)), () -> tended(second),
				() -> tended(last), () -> tended(second), () -> tended(last)))).startsWith("200");
		tended(second);
		for (int day = 0; day < 5; day++) {
			assertThat(api.bookings.seats(api.ride(schedule, day))).containsOnly(1);
		}
	}

	private String tended(UUID id) {
		round.tend(id);
		return "tended";
	}

	/** An active one whose coming days are free but not booked yet. */
	private UUID emptied(Schedule schedule) throws Exception {
		UUID id = api.repeated(hana, schedule, EVERY_DAY);
		api.patched(hana, id, PAUSE).andExpect(status().isOk());
		db.execute("UPDATE booking.recurring_seat_bookings SET status = 'ACTIVE', pause_reason = NULL WHERE id = ?", id);
		assertThat(api.booked(id)).isEmpty();
		return id;
	}

}
