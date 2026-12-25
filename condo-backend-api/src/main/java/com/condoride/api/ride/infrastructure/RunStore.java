package com.condoride.api.ride.infrastructure;

import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.condoride.api.ride.application.RideStatus;
import com.condoride.jooq.ride.tables.records.RideLocationPointsRecord;
import com.condoride.jooq.ride.tables.records.RidePositionsRecord;
import org.jooq.DSLContext;
import org.jooq.impl.DSL;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.ride.Tables.RIDES;
import static com.condoride.jooq.ride.Tables.RIDE_LOCATION_POINTS;
import static com.condoride.jooq.ride.Tables.RIDE_POSITIONS;

/** The latest position of running rides, and the trail with its monthly partitions. */
@Repository
public class RunStore {

	private static final String PARTITION_PREFIX = "ride_location_points_";

	private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("uuuu_MM");

	private final DSLContext db;

	RunStore(DSLContext db) {
		this.db = db;
	}

	// ------------------------------------------------------------------------------------------------ position

	/** By ride id; rides without a position, or only one recorded before {@code since}, are left out. */
	public Map<UUID, RidePositionsRecord> positions(Collection<UUID> rideIds, Instant since) {
		return db.selectFrom(RIDE_POSITIONS)
			.where(RIDE_POSITIONS.RIDE_ID.in(rideIds))
			.and(RIDE_POSITIONS.RECORDED_AT.ge(since))
			.fetchMap(RIDE_POSITIONS.RIDE_ID);
	}

	/**
	 * Makes the location batches of one ride wait for each other until the transaction ends, without locking the ride:
	 * bookings are not held up, and a batch that is sent twice finds the points of the first one.
	 */
	public Optional<RidePositionsRecord> lockPosition(UUID rideId) {
		lockBatches(rideId);
		return db.selectFrom(RIDE_POSITIONS).where(RIDE_POSITIONS.RIDE_ID.eq(rideId)).fetchOptional();
	}

	private void lockBatches(UUID rideId) {
		db.select(DSL.field("pg_advisory_xact_lock(hashtextextended({0}, 16))", Object.class,
				DSL.val("ride-position:" + rideId)))
			.execute();
	}

	/** Every column that is set on the record; the others keep their value. */
	public void savePosition(RidePositionsRecord position) {
		db.insertInto(RIDE_POSITIONS).set(position).onConflict(RIDE_POSITIONS.RIDE_ID).doUpdate().set(position).execute();
	}

	/** Not when a newer estimate is there already. */
	public void saveLegs(UUID rideId, Instant from, Integer[] stopSeqs, Integer[] driveSeconds, boolean approximate) {
		db.update(RIDE_POSITIONS)
			.set(RIDE_POSITIONS.LEGS_FROM, from)
			.set(RIDE_POSITIONS.LEGS_STOP_SEQS, stopSeqs)
			.set(RIDE_POSITIONS.LEGS_DRIVE_S, driveSeconds)
			.set(RIDE_POSITIONS.LEGS_APPROXIMATE, approximate)
			.where(RIDE_POSITIONS.RIDE_ID.eq(rideId))
			.and(RIDE_POSITIONS.LEGS_FROM.isNull().or(RIDE_POSITIONS.LEGS_FROM.le(from)))
			.execute();
	}

	/**
	 * For a ride that ends in this transaction. A batch that is being stored goes first and its position is deleted
	 * here; a later one waits for the commit and then sees that the ride has ended.
	 */
	public void forgetPosition(UUID rideId) {
		lockBatches(rideId);
		db.deleteFrom(RIDE_POSITIONS).where(RIDE_POSITIONS.RIDE_ID.eq(rideId)).execute();
	}

	/** Leftovers of rides that ended without {@link #forgetPosition}, for example by hand in the database. */
	public int forgetEnded() {
		return db.deleteFrom(RIDE_POSITIONS)
			.where(DSL.notExists(DSL.selectOne()
				.from(RIDES)
				.where(RIDES.ID.eq(RIDE_POSITIONS.RIDE_ID))
				.and(RIDES.STATUS.in(RideStatus.READY_TO_DEPART.name(), RideStatus.IN_PROGRESS.name()))))
			.execute();
	}

	// ------------------------------------------------------------------------------------------------ trail

	public List<Instant> trailTimes(UUID rideId, Instant from, Instant to) {
		return db.select(RIDE_LOCATION_POINTS.RECORDED_AT)
			.from(RIDE_LOCATION_POINTS)
			.where(RIDE_LOCATION_POINTS.RIDE_ID.eq(rideId))
			.and(RIDE_LOCATION_POINTS.RECORDED_AT.between(from, to))
			.fetch(RIDE_LOCATION_POINTS.RECORDED_AT);
	}

	public void appendTrail(List<RideLocationPointsRecord> points) {
		db.batchInsert(points).execute();
	}

	/** Creates the partitions of these UTC months that do not exist yet. */
	public void createPartitions(List<YearMonth> months) {
		// Several instances start at the same time.
		db.select(DSL.field("pg_advisory_xact_lock(hashtextextended('ride-location-partitions', 16))", Object.class))
			.execute();
		List<YearMonth> existing = partitions();
		for (YearMonth month : months) {
			if (!existing.contains(month)) {
				db.execute("CREATE TABLE {0} PARTITION OF {1} FOR VALUES FROM ({2}) TO ({3})", partition(month),
						RIDE_LOCATION_POINTS, DSL.inline(start(month)), DSL.inline(start(month.plusMonths(1))));
			}
		}
	}

	public void dropPartition(YearMonth month) {
		db.dropTable(partition(month)).execute();
	}

	/** The months that have a partition. */
	public List<YearMonth> partitions() {
		return db.select(DSL.field("c.relname", String.class))
			.from("pg_inherits i JOIN pg_class c ON c.oid = i.inhrelid")
			.where("i.inhparent = 'ride.ride_location_points'::regclass")
			.fetch(0, String.class)
			.stream()
			.flatMap(name -> month(name).stream())
			.sorted()
			.toList();
	}

	private static org.jooq.Table<?> partition(YearMonth month) {
		return DSL.table(DSL.name("ride", PARTITION_PREFIX + MONTH.format(month)));
	}

	private static Optional<YearMonth> month(String partition) {
		try {
			return partition.startsWith(PARTITION_PREFIX)
					? Optional.of(YearMonth.parse(partition.substring(PARTITION_PREFIX.length()), MONTH))
					: Optional.empty();
		}
		catch (DateTimeParseException ex) {
			return Optional.empty(); // made by hand: not ours to drop
		}
	}

	private static String start(YearMonth month) {
		LocalDate day = month.atDay(1);
		return day.atStartOfDay(ZoneOffset.UTC).toInstant().toString();
	}

}
