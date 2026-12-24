package com.condoride.api.platform.persistence;

import com.condoride.api.IntegrationTest;
import org.jooq.DSLContext;
import org.jooq.DataType;
import org.jooq.Field;
import org.jooq.Record;
import org.jooq.impl.SQLDataType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.LineString;
import org.locationtech.jts.geom.Point;

import org.springframework.beans.factory.annotation.Autowired;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.name;
import static org.jooq.impl.DSL.table;

/** PostGIS geometry and geography columns round-trip through jOOQ as JTS geometries (W-4). */
@IntegrationTest
class JtsGeometryBindingTests {

	static final DataType<Geometry> GEOMETRY = SQLDataType.OTHER.asConvertedDataType(new JtsGeometryBinding());

	static final Field<Integer> ID = field(name("id"), Integer.class);

	static final Field<Geometry> LOCATION = field(name("location"), GEOMETRY);

	static final Field<Geometry> ROUTE = field(name("route"), GEOMETRY);

	// Sample coordinates only (not the pilot gazetteer): Ayat area and Megenagna.
	static final Point AYAT = Geo.point(9.0215, 38.8812);

	static final Point MEGENAGNA = Geo.point(9.0203, 38.8019);

	@Autowired
	DSLContext db;

	@BeforeEach
	void createTable() {
		db.execute("""
				CREATE TABLE platform.binding_probe (
				  id int PRIMARY KEY,
				  location geography(Point,4326),
				  route geometry(LineString,4326))""");
	}

	@AfterEach
	void dropTable() {
		db.execute("DROP TABLE platform.binding_probe");
	}

	@Test
	void pointsAndLinesRoundTrip() {
		LineString line = Geo.line(9.0215, 38.8812, 9.0203, 38.8019);
		db.insertInto(table(name("platform", "binding_probe")), ID, LOCATION, ROUTE).values(1, AYAT, line).execute();

		Record row = db.select(LOCATION, ROUTE).from(table(name("platform", "binding_probe"))).fetchSingle();
		Point location = (Point) row.get(LOCATION);
		assertThat(location.getY()).isCloseTo(9.0215, within(1e-9));
		assertThat(location.getX()).isCloseTo(38.8812, within(1e-9));
		assertThat(location.getSRID()).isEqualTo(Geo.WGS84);
		assertThat(row.get(ROUTE).equalsExact(line, 1e-9)).isTrue();
	}

	@Test
	void geographyDistancesAreInMetres() {
		db.insertInto(table(name("platform", "binding_probe")), ID, LOCATION).values(1, AYAT).execute();
		Double metres = db.select(field("ST_Distance({0}, {1}::geography)", Double.class, LOCATION,
				org.jooq.impl.DSL.val(MEGENAGNA, GEOMETRY)))
			.from(table(name("platform", "binding_probe")))
			.fetchSingle()
			.value1();
		// About 8.7 km east-west at this latitude.
		assertThat(metres).isBetween(8_000.0, 9_500.0);
	}

	@Test
	void nullsStayNull() {
		db.insertInto(table(name("platform", "binding_probe")), ID, LOCATION).values(1, (Geometry) null).execute();
		assertThat(db.select(LOCATION).from(table(name("platform", "binding_probe"))).fetchSingle().value1()).isNull();
	}

}
