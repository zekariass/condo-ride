package com.condoride.api.settlement.application.finance;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.condoride.api.StaffTokens;
import com.condoride.api.StaffTokens.Staff;
import com.condoride.api.booking.application.RideSettlement;
import com.condoride.api.booking.application.RideSettlement.Carried;
import com.condoride.api.booking.application.RideSettlement.CompletedRide;
import com.condoride.api.booking.application.RideSettlement.Paid;
import com.condoride.api.ledger.application.Ledger;
import com.condoride.api.ledger.application.LedgerAccount;
import com.condoride.api.platform.money.Money;
import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.platform.storage.InMemoryObjectStorage;
import com.condoride.api.platform.time.TimeConfig;
import com.condoride.api.ride.application.RideFixtures;
import com.jayway.jsonpath.JsonPath;
import org.jooq.DSLContext;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Drivers who owe commission, and the calls that finance staff make about them. */
@Component
class FinanceFixture {

	static final byte[] PDF = "%PDF-1.7 a bank receipt for a test".getBytes(StandardCharsets.US_ASCII);

	private final MockMvc mvc;

	private final AccessTokens tokens;

	private final RideSettlement settlement;

	private final TransactionTemplate tx;

	private final InMemoryObjectStorage storage;

	private final Ledger ledger;

	final DSLContext db;

	FinanceFixture(MockMvc mvc, DSLContext db, AccessTokens tokens, RideSettlement settlement, TransactionTemplate tx,
			InMemoryObjectStorage storage, Ledger ledger) {
		this.mvc = mvc;
		this.db = db;
		this.tokens = tokens;
		this.settlement = settlement;
		this.tx = tx;
		this.storage = storage;
		this.ledger = ledger;
	}

	/** @param rides in the order in which they were completed */
	record Debtor(RideFixtures.Driver driver, List<UUID> rides) {

		UUID id() {
			return driver.id();
		}

		String path() {
			return "/cash-positions/" + driver.id();
		}

	}

	Staff staff(String... roles) {
		return new StaffTokens(db, tokens).staff(roles);
	}

	/** A driver with one completed cash ride per commission, in santim; the fares are ten times as much. */
	Debtor owing(long... commissions) throws Exception {
		RideFixtures rides = new RideFixtures(mvc, db, tokens);
		RideFixtures.Driver driver = rides.driver();
		RideFixtures.Route route = rides.route();
		List<UUID> ids = new ArrayList<>();
		for (int i = 0; i < commissions.length; i++) {
			UUID ride = UUID.fromString(JsonPath.read(RideFixtures.body(rides
				.as(driver, post("/v1/driver/rides"), RideFixtures.ride(driver, route, RideFixtures.morning(i + 1), 4))
				.andExpect(status().isCreated())), "$.id"));
			settle(driver.id(), ride, commissions[i]);
			ids.add(ride);
		}
		return new Debtor(driver, ids);
	}

	private void settle(UUID driverId, UUID rideId, long commission) {
		tx.executeWithoutResult(status -> settlement.settle(new CompletedRide(rideId, driverId, Instant.now(), 4,
				List.of(new Carried(UUID.randomUUID(), 1, Paid.CASH, Money.etb(commission * 10), Money.etb(0),
						Money.etb(commission))))));
	}

	/** In the driver's order of rides. */
	UUID liability(Debtor debtor, int ride) {
		return db.fetchValue("SELECT id FROM settlement.commission_liabilities WHERE ride_id = ?", debtor.rides().get(ride))
			.toString()
			.transform(UUID::fromString);
	}

	/** What the ledger says, not the position. */
	long owed(Debtor debtor) {
		return ledger.balance(LedgerAccount.DRIVER_COMMISSION_RECEIVABLE, debtor.id()).amountMinor();
	}

	long prepaid(Debtor debtor) {
		return ledger.balance(LedgerAccount.DRIVER_PREPAID_BALANCE, debtor.id()).amountMinor();
	}

	ResultActions call(Staff staff, String method, String path, String json) throws Exception {
		return call(staff, method, path, json, UUID.randomUUID().toString());
	}

	ResultActions call(Staff staff, String method, String path, String json, String key) throws Exception {
		var request = request(HttpMethod.valueOf(method), "/admin/v1" + path)
			.header(HttpHeaders.AUTHORIZATION, staff.bearer())
			.header("Idempotency-Key", key);
		if (json != null) {
			request.contentType(MediaType.APPLICATION_JSON).content(json);
		}
		return mvc.perform(request);
	}

	/** Announces a file and puts this content where the browser would. */
	UUID upload(Staff staff, String contentType, long announced, byte[] content) throws Exception {
		String answer = body(call(staff, "POST", "/finance/evidence",
				"{\"contentType\":\"%s\",\"sizeBytes\":%d}".formatted(contentType, announced))
			.andExpect(status().isCreated()));
		if (content != null) {
			storage.put(JsonPath.read(answer, "$.upload.url"), content);
		}
		return UUID.fromString(JsonPath.read(answer, "$.evidenceId"));
	}

	UUID receipt(Staff staff) throws Exception {
		return upload(staff, "application/pdf", PDF.length, PDF);
	}

	static String reference() {
		return "FT" + UUID.randomUUID().toString().substring(0, 18).toUpperCase();
	}

	static LocalDate today() {
		return LocalDate.now(TimeConfig.ADDIS_ABABA);
	}

	static String settlement(long amount, String reference, UUID evidence) {
		return """
				{"amount":{"amountMinor":%d,"currency":"ETB"},"method":"BANK_TRANSFER","reference":"%s","paidOn":"%s",
				"evidenceId":"%s"}""".formatted(amount, reference, today(), evidence);
	}

	static String limits(int maxRides, long maxAmount) {
		return "{\"maxRides\":%d,\"maxAmount\":{\"amountMinor\":%d,\"currency\":\"ETB\"},\"reason\":\"Agreed with operations\"}"
			.formatted(maxRides, maxAmount);
	}

	static String reason(String reason) {
		return "{\"reason\":\"" + reason + "\"}";
	}

	/** A request for a transfer with a new receipt and reference. @return its id */
	String settlementRequest(Staff officer, Debtor debtor, long amount) throws Exception {
		return requested(call(officer, "POST", debtor.path() + "/settlements",
				settlement(amount, reference(), receipt(officer))));
	}

	static String requested(ResultActions answer) throws Exception {
		return JsonPath.read(body(answer.andExpect(status().isAccepted())), "$.id");
	}

	ResultActions approve(Staff staff, String approval) throws Exception {
		return decide(staff, approval, "approve");
	}

	/** @param decision approve, reject or withdraw */
	ResultActions decide(Staff staff, String approval, String decision) throws Exception {
		return call(staff, "POST", "/approvals/" + approval + "/" + decision, "reject".equals(decision)
				? "{\"version\":0,\"reason\":\"Not on the statement\"}" : "{\"version\":0}");
	}

	/** Action and role of the audit entries, oldest first. */
	List<String> audit(String approval) {
		return db.fetchValues("SELECT action || ':' || coalesce(actor_role, '-') FROM admin.audit_logs WHERE target_type = "
				+ "'APPROVAL' AND target_id = '" + approval + "' ORDER BY at, id")
			.stream()
			.map(Object::toString)
			.toList();
	}

	static String body(ResultActions result) throws Exception {
		return result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
	}

}
