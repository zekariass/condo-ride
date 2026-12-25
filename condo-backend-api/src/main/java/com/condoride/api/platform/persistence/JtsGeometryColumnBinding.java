package com.condoride.api.platform.persistence;

import java.sql.SQLException;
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

/**
 * {@link JtsGeometryBinding} for PostGIS {@code geometry} columns. jOOQ's code generator types those as its own
 * {@link org.jooq.Geometry} (unlike {@code geography}, which it does not know), so the binding's database type must
 * be {@code org.jooq.Geometry}; the wire format and the {@code ?::geometry} cast are the same.
 */
public class JtsGeometryColumnBinding implements Binding<org.jooq.Geometry, Geometry> {

	private static final Converter<org.jooq.Geometry, Geometry> CONVERTER = Converter.ofNullable(
			org.jooq.Geometry.class, Geometry.class, value -> JtsGeometryBinding.fromDatabase(value.data()),
			geometry -> org.jooq.Geometry.valueOf(JtsGeometryBinding.toDatabase(geometry)));

	@Override
	public Converter<org.jooq.Geometry, Geometry> converter() {
		return CONVERTER;
	}

	@Override
	public void sql(BindingSQLContext<Geometry> ctx) {
		if (ctx.render().paramType() == org.jooq.conf.ParamType.INLINED) {
			ctx.render().visit(org.jooq.impl.DSL.inline(JtsGeometryBinding.toDatabase(ctx.value()))).sql("::geometry");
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
	public void set(BindingSetStatementContext<Geometry> ctx) throws SQLException {
		Geometry value = ctx.value();
		if (value == null) {
			ctx.statement().setNull(ctx.index(), Types.VARCHAR);
		}
		else {
			ctx.statement().setString(ctx.index(), JtsGeometryBinding.toDatabase(value));
		}
	}

	@Override
	public void set(BindingSetSQLOutputContext<Geometry> ctx) throws SQLFeatureNotSupportedException {
		throw new SQLFeatureNotSupportedException();
	}

	@Override
	public void get(BindingGetResultSetContext<Geometry> ctx) throws SQLException {
		ctx.value(JtsGeometryBinding.fromDatabase(ctx.resultSet().getString(ctx.index())));
	}

	@Override
	public void get(BindingGetStatementContext<Geometry> ctx) throws SQLException {
		ctx.value(JtsGeometryBinding.fromDatabase(ctx.statement().getString(ctx.index())));
	}

	@Override
	public void get(BindingGetSQLInputContext<Geometry> ctx) throws SQLFeatureNotSupportedException {
		throw new SQLFeatureNotSupportedException();
	}

}
