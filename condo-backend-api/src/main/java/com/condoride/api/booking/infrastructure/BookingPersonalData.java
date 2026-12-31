package com.condoride.api.booking.infrastructure;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.condoride.api.booking.application.BookingStatus;
import com.condoride.api.booking.application.BookingTypes.CancelledBy;
import com.condoride.api.booking.application.RepeatTypes.EndReason;
import com.condoride.api.booking.application.RepeatTypes.PauseReason;
import com.condoride.api.booking.application.RepeatTypes.RepeatStatus;
import com.condoride.api.geo.application.PlaceCatalog;
import com.condoride.api.geo.application.PlaceCatalog.StopPlace;
import com.condoride.api.platform.money.Money;
import com.condoride.api.platform.privacy.DataCopy;
import com.condoride.api.platform.privacy.DataCopy.Chapter;
import com.condoride.api.platform.privacy.DataCopy.Name;
import com.condoride.api.platform.privacy.DataCopy.Weekdays;
import com.condoride.api.platform.privacy.DataCopy.Word;
import com.condoride.api.platform.privacy.OpenBusiness;
import com.condoride.api.platform.privacy.PersonalData;
import com.condoride.jooq.booking.tables.records.BookingsRecord;
import com.condoride.jooq.booking.tables.records.RecurringSeatBookingsRecord;
import org.jooq.DSLContext;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.booking.Tables.BOOKINGS;
import static com.condoride.jooq.booking.Tables.BOOKING_STATUS_HISTORY;
import static com.condoride.jooq.booking.Tables.BOOKING_TRAVELLERS;
import static com.condoride.jooq.booking.Tables.RECURRING_SEAT_BOOKINGS;

/** Bookings stay for the accounts, without what the passenger wrote. */
@Repository
class BookingPersonalData implements PersonalData {

	private final DSLContext db;

	private final BookingStore bookings;

	private final RepeatStore repeats;

	private final PlaceCatalog places;

	BookingPersonalData(DSLContext db, BookingStore bookings, RepeatStore repeats, PlaceCatalog places) {
		this.db = db;
		this.bookings = bookings;
		this.repeats = repeats;
		this.places = places;
	}

	@Override
	public Set<OpenBusiness> openBusiness(UUID userId) {
		return db.fetchExists(BOOKINGS,
				BOOKINGS.BOOKER_USER_ID.eq(userId)
					.and(BOOKINGS.STATUS.in(BookingStatus.ACTIVE.stream().map(Enum::name).toList())))
							? Set.of(OpenBusiness.BOOKED_RIDES) : Set.of();
	}

	@Override
	public void closing(UUID userId, Instant now) {
		bookings.lockPassenger(userId);
		for (RecurringSeatBookingsRecord repeat : repeats.openOf(userId)) {
			if (RepeatStatus.ACTIVE.name().equals(repeat.getStatus())) {
				repeats.update(
						repeat.setStatus(RepeatStatus.PAUSED.name()).setPauseReason(PauseReason.PASSENGER.name()), now);
			}
		}
	}

	@Override
	public void erase(UUID userId, Instant now) {
		bookings.lockPassenger(userId);
		for (RecurringSeatBookingsRecord repeat : repeats.openOf(userId)) {
			repeats.update(repeat.setStatus(RepeatStatus.ENDED.name())
				.setPauseReason(null)
				.setEndReason(EndReason.PASSENGER.name()), now);
		}
		db.update(BOOKINGS)
			.setNull(BOOKINGS.BLOCK_LABEL)
			.setNull(BOOKINGS.BLOCK_LOCATION)
			.where(BOOKINGS.BOOKER_USER_ID.eq(userId))
			.and(BOOKINGS.BLOCK_LABEL.isNotNull())
			.execute();
		db.deleteFrom(BOOKING_TRAVELLERS)
			.where(BOOKING_TRAVELLERS.BOOKING_ID
				.in(db.select(BOOKINGS.ID).from(BOOKINGS).where(BOOKINGS.BOOKER_USER_ID.eq(userId))))
			.execute();
		db.update(BOOKING_STATUS_HISTORY)
			.setNull(BOOKING_STATUS_HISTORY.REASON)
			.where(BOOKING_STATUS_HISTORY.ACTOR_TYPE.eq("PASSENGER"))
			.and(BOOKING_STATUS_HISTORY.ACTOR_ID.eq(userId))
			.and(BOOKING_STATUS_HISTORY.BOOKING_ID
				.in(db.select(BOOKINGS.ID).from(BOOKINGS).where(BOOKINGS.BOOKER_USER_ID.eq(userId))))
			.execute();
		db.update(BOOKINGS)
			.setNull(BOOKINGS.CANCEL_REASON)
			.where(BOOKINGS.BOOKER_USER_ID.eq(userId))
			.and(BOOKINGS.CANCELLED_BY_TYPE.eq(CancelledBy.PASSENGER.name()))
			.execute();
	}

	@Override
	public void copyTo(UUID userId, DataCopy copy) {
		List<BookingsRecord> trips = db.selectFrom(BOOKINGS)
			.where(BOOKINGS.BOOKER_USER_ID.eq(userId))
			.orderBy(BOOKINGS.PICKUP_AT.desc(), BOOKINGS.ID.desc())
			.fetch();
		List<RecurringSeatBookingsRecord> repeating = db.selectFrom(RECURRING_SEAT_BOOKINGS)
			.where(RECURRING_SEAT_BOOKINGS.PASSENGER_USER_ID.eq(userId))
			.orderBy(RECURRING_SEAT_BOOKINGS.CREATED_AT.desc())
			.fetch();
		Map<UUID, StopPlace> stops = places.findAll(Stream
			.concat(trips.stream().flatMap(trip -> Stream.of(trip.getPickupPlaceId(), trip.getDropoffPlaceId())),
					repeating.stream()
						.flatMap(repeat -> Stream.of(repeat.getPickupPlaceId(), repeat.getDropoffPlaceId())))
			.collect(Collectors.toSet()));

		var bookingRows = copy.table(Chapter.BOOKINGS, "code", "pickupAt", "from", "to", "seats", "price", "payment", "status",
				"bookedAt", "note", "block");
		trips.forEach(trip -> bookingRows.row(trip.getCode(), trip.getPickupAt(), name(stops, trip.getPickupPlaceId()),
				name(stops, trip.getDropoffPlaceId()), trip.getSeats(),
				new Money(trip.getPassengerPayableMinor(), trip.getCurrency()), new Word(trip.getPaymentMethod()),
				new Word(trip.getStatus()), trip.getCreatedAt(),
				CancelledBy.PASSENGER.name().equals(trip.getCancelledByType()) ? trip.getCancelReason() : null,
				trip.getBlockLabel()));

		var repeatRows = copy.table(Chapter.REPEATS, "days", "time", "from", "to", "seats", "status", "since", "until");
		repeating.forEach(repeat -> repeatRows.row(new Weekdays(repeat.getDaysOfWeek()), repeat.getAgreedDepartureTime(),
				name(stops, repeat.getPickupPlaceId()), name(stops, repeat.getDropoffPlaceId()), repeat.getSeats(),
				new Word(repeat.getStatus()), repeat.getValidFrom(), repeat.getValidUntil()));
	}

	private static Name name(Map<UUID, StopPlace> stops, UUID placeId) {
		StopPlace place = stops.get(placeId);
		return place == null ? null : new Name(place.nameEn(), place.nameAm());
	}

}
