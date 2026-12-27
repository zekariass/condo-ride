package com.condoride.api.platform.web;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import javax.sql.DataSource;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;

import com.condoride.api.platform.money.Money;
import com.condoride.api.platform.web.idempotency.Idempotent;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import io.swagger.v3.oas.annotations.Hidden;
import org.jooq.DSLContext;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Endpoints that exist only in tests, to exercise the platform's HTTP contract. Hidden from the OpenAPI export. */
@Hidden
@RestController
class TestEndpoints {

	static final AtomicInteger ORDERS_CREATED = new AtomicInteger();

	private final DSLContext db;

	private final DataSource database;

	TestEndpoints(DSLContext db, DataSource database) {
		this.db = db;
		this.database = database;
	}

	record OrderRequest(@NotBlank String item, @Min(1) int seats) {
	}

	record OrderResponse(int number, String item, int seats, Money total) {
	}

	@Idempotent
	@PostMapping("/v1/test/orders")
	@ResponseStatus(HttpStatus.CREATED)
	OrderResponse create(@Valid @RequestBody OrderRequest request) {
		int number = ORDERS_CREATED.incrementAndGet();
		return new OrderResponse(number, request.item(), request.seats(), Money.birr(60).times(request.seats()));
	}

	@Idempotent
	@PostMapping("/v1/test/orders/{id}/cancel")
	Map<String, Object> cancel(@PathVariable String id) {
		throw new ApiException(ErrorCode.INVALID_STATE);
	}

	/** Breaks a database constraint with a phone number in the row: {@code check} or {@code unique}. */
	@PostMapping("/v1/test/integrity/{kind}")
	void integrity(@PathVariable String kind, @RequestBody PhoneRow row) {
		String sql = "INSERT INTO identity.users (id, phone_e164) VALUES (?, ?)";
		db.execute(sql, UUID.randomUUID(), row.phone());
		if (kind.equals("unique")) {
			db.execute(sql, UUID.randomUUID(), row.phone());
		}
	}

	record PhoneRow(String phone) {
	}

	/** What a request meets when all connections of the pool are taken: a pool of one, and it is taken. */
	@PostMapping("/v1/test/overload")
	void overload() throws SQLException {
		HikariConfig one = new HikariConfig();
		one.setDataSource(database);
		one.setMaximumPoolSize(1);
		one.setConnectionTimeout(250);
		try (HikariDataSource pool = new HikariDataSource(one); Connection taken = pool.getConnection()) {
			new TransactionTemplate(new DataSourceTransactionManager(pool)).executeWithoutResult(status -> {
			});
		}
	}

	@PostMapping("/v1/test/boom")
	void boom() {
		throw new IllegalStateException("internal detail that must not leak");
	}

}
