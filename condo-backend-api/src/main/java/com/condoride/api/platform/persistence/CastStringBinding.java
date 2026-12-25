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
import org.jooq.conf.ParamType;
import org.jooq.impl.DSL;

/**
 * Maps a PostgreSQL type that has a text form ({@code inet}, {@code citext}) to {@link String}, binding parameters
 * as {@code ?::<type>} so that comparisons use the column type's own operators (for example case-insensitive
 * {@code citext} equality) instead of falling back to {@code text}.
 */
abstract class CastStringBinding implements Binding<Object, String> {

	private static final Converter<Object, String> CONVERTER = Converter.ofNullable(Object.class, String.class,
			Object::toString, value -> value);

	private final String castType;

	CastStringBinding(String castType) {
		this.castType = castType;
	}

	@Override
	public Converter<Object, String> converter() {
		return CONVERTER;
	}

	@Override
	public void sql(BindingSQLContext<String> ctx) {
		if (ctx.render().paramType() == ParamType.INLINED) {
			ctx.render().visit(DSL.inline(ctx.value())).sql("::" + castType);
		}
		else {
			ctx.render().sql(ctx.variable()).sql("::" + castType);
		}
	}

	@Override
	public void register(BindingRegisterContext<String> ctx) throws SQLFeatureNotSupportedException {
		throw new SQLFeatureNotSupportedException(castType + " OUT parameters are not supported");
	}

	@Override
	public void set(BindingSetStatementContext<String> ctx) throws SQLException {
		if (ctx.value() == null) {
			ctx.statement().setNull(ctx.index(), Types.VARCHAR);
		}
		else {
			ctx.statement().setString(ctx.index(), ctx.value());
		}
	}

	@Override
	public void set(BindingSetSQLOutputContext<String> ctx) throws SQLFeatureNotSupportedException {
		throw new SQLFeatureNotSupportedException();
	}

	@Override
	public void get(BindingGetResultSetContext<String> ctx) throws SQLException {
		ctx.value(ctx.resultSet().getString(ctx.index()));
	}

	@Override
	public void get(BindingGetStatementContext<String> ctx) throws SQLException {
		ctx.value(ctx.statement().getString(ctx.index()));
	}

	@Override
	public void get(BindingGetSQLInputContext<String> ctx) throws SQLFeatureNotSupportedException {
		throw new SQLFeatureNotSupportedException();
	}

}
