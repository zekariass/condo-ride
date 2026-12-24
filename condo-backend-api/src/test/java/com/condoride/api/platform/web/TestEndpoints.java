package com.condoride.api.platform.web;

import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;

import com.condoride.api.platform.money.Money;
import com.condoride.api.platform.web.idempotency.Idempotent;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import io.swagger.v3.oas.annotations.Hidden;

import org.springframework.http.HttpStatus;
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

	@PostMapping("/v1/test/boom")
	void boom() {
		throw new IllegalStateException("internal detail that must not leak");
	}

}
