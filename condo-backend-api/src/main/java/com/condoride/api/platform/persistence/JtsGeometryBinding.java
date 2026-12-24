package com.condoride.api.platform.persistence;

import java.sql.SQLFeatureNotSupportedException;
import java.sql.Types;

import org.jooq.Binding;
import org.jooq.BindingGetResultSetContext;
import org.jooq.BindingGetSQLInputContext;
import org.jooq.BindingGetStatementContext;
import org.jooq.BindingRegisterContext;
import org.jooq.BindingSQLContext;
import org.jooq.BindingSetSQLOutputContext;
import org.jooq.BindingSetStatementContext;
import org.jooq.Converter;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.io.ParseException;
import org.locationtech.jts.io.WKBReader;
import org.locationtech.jts.io.WKBWriter;

/**
 * Maps PostGIS {@code geometry} and {@code geography} columns to JTS {@link Geometry} without the PostGIS JDBC
 * extension (technical design §19). PostgreSQL returns both types as hex-encoded EWKB text; values are sent back
 * the same way and cast with {@code ::geometry} (PostGIS casts implicitly to {@code geography} on assignment).
 * The SRID travels inside the EWKB, so always set it on JTS geometries (4326 for WGS 84 coordinates).
 */
public class JtsGeometryBinding implements Binding<Object, Geometry> {

	private static final Converter<Object, Geometry> CONVERTER = Converter.ofNullable(Object.class, Geometry.class,
			JtsGeometryBinding::fromDatabase, JtsGeometryBinding::toDatabase);

	@Override
	public Converter<Object, Geometry> converter() {
		return CONVERTER;
	}

	@Override
	public void sql(BindingSQLContext<Geometry> ctx) {
		if (ctx.render().paramType() == org.jooq.conf.ParamType.INLINED) {
			ctx.render().visit(org.jooq.impl.DSL.inline(toDatabase(ctx.value()))).sql("::geometry");
		}
		else {
			ctx.render().sql(ctx.variable()).sql("::geometry");
		}
	}

	@Override
	public void register(BindingRegisterContext<Geometry> ctx) throws SQLFeatureNotSupportedException {
		throw new SQLFeatureNotSupportedException("geometry OUT parameters are not supported");
	}

	@Override
	public void set(BindingSetStatementContext<Geometry> ctx) throws java.sql.SQLException {
		Geometry value = ctx.value();
		if (value == null) {
			ctx.statement().setNull(ctx.index(), Types.VARCHAR);
		}
		else {
			ctx.statement().setString(ctx.index(), toDatabase(value));
		}
	}

	@Override
	public void set(BindingSetSQLOutputContext<Geometry> ctx) throws SQLFeatureNotSupportedException {
		throw new SQLFeatureNotSupportedException();
	}

	@Override
	public void get(BindingGetResultSetContext<Geometry> ctx) throws java.sql.SQLException {
		ctx.value(fromDatabase(ctx.resultSet().getString(ctx.index())));
	}

	@Override
	public void get(BindingGetStatementContext<Geometry> ctx) throws java.sql.SQLException {
		ctx.value(fromDatabase(ctx.statement().getString(ctx.index())));
	}

	@Override
	public void get(BindingGetSQLInputContext<Geometry> ctx) throws SQLFeatureNotSupportedException {
		throw new SQLFeatureNotSupportedException();
	}

	static Geometry fromDatabase(Object value) {
		if (value == null) {
			return null;
		}
		try {
			return new WKBReader().read(WKBReader.hexToBytes(value.toString()));
		}
		catch (ParseException ex) {
			throw new IllegalArgumentException("invalid EWKB from database", ex);
		}
	}

	static String toDatabase(Geometry geometry) {
		if (geometry == null) {
			return null;
		}
		if (geometry.getSRID() == 0) {
			throw new IllegalArgumentException("geometry must have an SRID (use 4326 for WGS 84)");
		}
		int dimension = Double.isNaN(geometry.getCoordinate().getZ()) ? 2 : 3;
		return WKBWriter.toHex(new WKBWriter(dimension, true).write(geometry));
	}

}
