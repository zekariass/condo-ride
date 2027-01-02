package com.condoride.api.booking.application;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.condoride.api.IntegrationTest;
import com.condoride.api.StaffTokens;
import com.condoride.api.StaffTokens.Staff;
import com.condoride.api.booking.application.BookingApi.Passenger;
import com.condoride.api.ledger.application.Ledger;
import com.condoride.api.ledger.application.LedgerAccount;
import com.condoride.api.notification.StoredMessages;
import com.condoride.api.payment.application.PaymentRounds;
import com.condoride.api.payment.infrastructure.TestPaymentProvider;
import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.platform.storage.InMemoryObjectStorage;
import com.condoride.api.platform.time.TimeConfig;
import com.condoride.api.ride.application.PublishedRides.Published;
import com.condoride.api.settlement.application.CheckViews.Check;
import com.condoride.api.settlement.application.CheckViews.Finding;
import com.condoride.api.settlement.application.FinanceChecks;
import com.condoride.api.settlement.infrastructure.finance.EvidenceStore;
import com.jayway.jsonpath.JsonPath;
import org.jooq.DSLContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static com.condoride.api.booking.application.BookingApi.body;
import static com.condoride.api.booking.application.BookingApi.booking;
import static com.condoride.api.booking.application.BookingApi.outcome;
import static com.condoride.api.booking.application.BookingApi.refused;
import static com.condoride.api.booking.application.BookingApi.together;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Finance sends money back to passengers and records it (payments document §6.9). */
@IntegrationTest
class SentRefundTests {

	private static final byte[] PDF = "%PDF-1.7 a bank receipt for a test".getBytes(StandardCharsets.US_ASCII);

	@Autowired
	MockMvc mvc;

	@Autowired
	DSLContext db;

	@Autowired
	AccessTokens tokens;

	@Autowired
	TestPaymentProvider provider;

	@Autowired
	InMemoryObjectStorage storage;

	@Autowired
	EvidenceStore evidence;

	@Autowired
	Ledger ledger;

	@Autowired
	FinanceChecks checks;

	@Autowired
	ApplicationContext context;

	private PaymentRounds rounds;

	private StoredMessages messages;

	private BookingApi api;

	private Passenger hana;

	private Staff officer;

	private Staff approver;

	@BeforeEach
	void setUp() {
		rounds = new PaymentRounds(context);
		PaymentRounds.online(db, true);
		messages = new StoredMessages(db);
		api = new BookingApi(mvc, db, tokens);
		hana = api.passenger();
		officer = new StaffTokens(db, tokens).staff("FINANCE_OFFICER");
		approver = new StaffTokens(db, tokens).staff("FINANCE_APPROVER");
	}

	@AfterEach
	void tearDown() {
		PaymentRounds.online(db, false);
	}

	/** @param amount in santim */
	private record Waiting(String id, UUID booking, String code, long amount) {
	}

	/** Booked, paid and cancelled in time. */
	private Waiting owed(Passenger passenger, Long fare) throws Exception {
		Published ride = api.rides.publish(Instant.now().plus(Duration.ofHours(5)), 4);
		String quote = api.quoted(passenger, ride, 0, 4, 1);
		if (fare != null) {
			db.execute("UPDATE pricing.fare_quotes SET fare_per_seat_minor = ?, fare_total_minor = ?, "
					+ "passenger_payable_minor = ? WHERE id = ?::uuid", fare, fare, fare, quote);
		}
		UUID booking = UUID.fromString(JsonPath.read(body(keyed(passenger, "/v1/bookings", booking(quote, "GATEWAY"))), "$.id"));
		UUID payment = UUID.fromString(JsonPath.read(body(keyed(passenger, "/v1/bookings/" + booking + "/payments", "")), "$.id"));
		provider.pay(db.resultQuery("SELECT reference FROM payment.payment_intents WHERE id = ?", payment)
			.fetchOne(0, String.class));
		rounds.check(payment);
		api.cancel(passenger, booking, api.token(passenger, booking)).andExpect(status().isOk());
		return db.resultQuery("SELECT r.id::text, b.id, b.code, r.amount_minor FROM payment.refunds r "
				+ "JOIN payment.payment_intents p ON p.id = r.payment_intent_id JOIN booking.bookings b ON b.id = p.subject_id "
				+ "WHERE b.id = ?", booking)
			.fetchSingle(row -> new Waiting(row.get(0, String.class), row.get(1, UUID.class), row.get(2, String.class),
					row.get(3, Long.class)));
	}

	private ResultActions keyed(Passenger passenger, String path, String json) throws Exception {
		return api.send(passenger, post(path).header("Idempotency-Key", UUID.randomUUID().toString()), json)
			.andExpect(status().isCreated());
	}

	private ResultActions call(Staff staff, String method, String path, String json) throws Exception {
		var request = request(HttpMethod.valueOf(method), "/admin/v1" + path)
			.header(HttpHeaders.AUTHORIZATION, staff.bearer())
			.header("Idempotency-Key", UUID.randomUUID().toString());
		return mvc.perform(json == null ? request : request.contentType(MediaType.APPLICATION_JSON).content(json));
	}

	private ResultActions read(String path) throws Exception {
		return call(officer, "GET", path, null);
	}

	private String receipt(Staff staff) throws Exception {
		String answer = body(call(staff, "POST", "/finance/evidence",
				"{\"contentType\":\"application/pdf\",\"sizeBytes\":%d}".formatted(PDF.length))
			.andExpect(status().isCreated()));
		storage.put(JsonPath.read(answer, "$.upload.url"), PDF);
		return JsonPath.read(answer, "$.evidenceId");
	}

	private static String reference() {
		return "FT" + UUID.randomUUID().toString().substring(0, 18).toUpperCase();
	}

	private static LocalDate today() {
		return LocalDate.now(TimeConfig.ADDIS_ABABA);
	}

	private static String transfer(String reference, LocalDate sentOn, String evidence) {
		return "{\"method\":\"BANK_TRANSFER\",\"reference\":\"%s\",\"sentOn\":\"%s\",\"evidenceId\":\"%s\"}"
			.formatted(reference, sentOn, evidence);
	}

	private ResultActions record(Staff staff, Waiting refund, String json) throws Exception {
		return call(staff, "POST", "/refunds/" + refund.id() + "/sent", json);
	}

	private ResultActions record(Waiting refund) throws Exception {
		return record(officer, refund, transfer(reference(), today(), receipt(officer)));
	}

	private List<String> audit(String refund) {
		return db.resultQuery("SELECT action || ':' || coalesce(actor_role, '-') FROM admin.audit_logs "
				+ "WHERE target_type = 'REFUND' AND target_id = ? ORDER BY at, id", refund).fetch(0, String.class);
	}

	private long balance(LedgerAccount account) {
		return ledger.balance(account).amountMinor();
	}

	private String phone(Passenger passenger) {
		return db.resultQuery("SELECT phone_e164 FROM identity.users WHERE id = ?", passenger.id())
			.fetchOne(0, String.class);
	}

	// ------------------------------------------------------------------------------------------------ recording

	@Test
	void aRefundIsRecordedOnceAndThePassengerHearsOfIt() throws Exception {
		Waiting refund = owed(hana, null);
		long payable = balance(LedgerAccount.REFUNDS_PAYABLE);
		long bank = balance(LedgerAccount.BANK);
		read("/refunds/" + refund.id()).andExpect(status().isOk())
			.andExpect(jsonPath("$.state").value("TO_SEND"))
			.andExpect(jsonPath("$.reason").value("PASSENGER_CANCELLED"))
			.andExpect(jsonPath("$.amount.amountMinor").value(refund.amount()))
			.andExpect(jsonPath("$.booking.code").value(refund.code()))
			.andExpect(jsonPath("$.booking.routeCode").isNotEmpty())
			.andExpect(jsonPath("$.payment.amount.amountMinor").value(refund.amount()))
			.andExpect(jsonPath("$.payment.reference").isNotEmpty())
			.andExpect(jsonPath("$.needsApproval").value(false))
			.andExpect(jsonPath("$.sent").doesNotExist());
		call(officer, "GET", "/refunds/" + refund.id() + "/evidence", null).andExpect(status().isNotFound());

		String typed = "ft 9/" + UUID.randomUUID().toString().substring(0, 12);
		String stored = typed.replace(" ", "").toUpperCase();
		String file = receipt(officer);
		record(officer, refund, transfer(typed, today(), file)).andExpect(status().isOk())
			.andExpect(jsonPath("$.state").value("SENT"))
			.andExpect(jsonPath("$.sent.method").value("BANK_TRANSFER"))
			.andExpect(jsonPath("$.sent.reference").value(stored))
			.andExpect(jsonPath("$.sent.sentOn").value(today().toString()))
			.andExpect(jsonPath("$.sent.recordedBy.name").value("Test Staff"));

		assertThat(balance(LedgerAccount.REFUNDS_PAYABLE)).isEqualTo(payable - refund.amount());
		assertThat(balance(LedgerAccount.BANK)).isEqualTo(bank - refund.amount());
		assertThat(messages.to(hana.id())).endsWith("MONEY_SENT");
		assertThat(messages.target(hana.id(), "MONEY_SENT")).isEqualTo("BOOKING " + refund.booking());
		api.view(hana, refund.booking()).andExpect(jsonPath("$.refund.sent").value(true));
		refused(record(refund), 409, "INVALID_STATE");

		// The nightly clean-up takes the uploaded object, not the receipt.
		evidence.forgetUploadObject(UUID.fromString(file));
		call(approver, "GET", "/refunds/" + refund.id() + "/evidence", null).andExpect(status().isOk())
			.andExpect(jsonPath("$.contentType").value("application/pdf"));
		assertThat(audit(refund.id())).containsExactly("REFUND_SENT:FINANCE_OFFICER",
				"REFUND_EVIDENCE_VIEWED:FINANCE_APPROVER");
		assertThat(db.resultQuery("SELECT string_agg(after::text, '') FROM admin.audit_logs WHERE target_id = ?", refund.id())
			.fetchOne(0, String.class)).doesNotContain(stored);
	}

	@Test
	void aLargeRefundWaitsForASecondPerson() throws Exception {
		Waiting refund = owed(hana, 150_000L);
		long bank = balance(LedgerAccount.BANK);
		String approval = JsonPath.read(body(record(refund).andExpect(status().isOk())
			.andExpect(jsonPath("$.state").value("WAITS_FOR_APPROVAL"))
			.andExpect(jsonPath("$.needsApproval").value(true))
			.andExpect(jsonPath("$.sent").doesNotExist())), "$.approvalId");
		assertThat(balance(LedgerAccount.BANK)).isEqualTo(bank);
		assertThat(messages.to(hana.id())).doesNotContain("MONEY_SENT");
		refused(record(refund), 409, "INVALID_STATE");
		read("/refunds?query=" + refund.code()).andExpect(jsonPath("$.items[0].state").value("WAITS_FOR_APPROVAL"));
		read("/approvals?targetId=" + refund.id()).andExpect(jsonPath("$.items[0].type").value("REFUND_SENT"))
			.andExpect(jsonPath("$.items[0].target.type").value("REFUND"))
			.andExpect(jsonPath("$.items[0].target.label").isNotEmpty())
			.andExpect(jsonPath("$.items[0].target.label").value(not(refund.id())))
			.andExpect(jsonPath("$.items[0].details.amount.amountMinor").value(150_000))
			.andExpect(jsonPath("$.items[0].details.paidOn").value(today().toString()))
			.andExpect(jsonPath("$.items[0].details.bookingCode").value(refund.code()));
		call(approver, "GET", "/approvals/" + approval + "/evidence", null).andExpect(status().isOk());

		call(approver, "POST", "/approvals/" + approval + "/approve", "{\"version\":0}").andExpect(status().isOk());
		read("/refunds/" + refund.id()).andExpect(jsonPath("$.state").value("SENT"))
			.andExpect(jsonPath("$.sent.recordedBy.id").value(officer.id().toString()))
			.andExpect(jsonPath("$.approvalId").doesNotExist());
		read("/refunds/" + refund.id() + "/evidence").andExpect(status().isOk());
		assertThat(balance(LedgerAccount.BANK)).isEqualTo(bank - 150_000);
		assertThat(messages.to(hana.id())).endsWith("MONEY_SENT");
	}

	@Test
	void aRefusedLargeRefundCanBeRecordedAgain() throws Exception {
		Waiting refund = owed(hana, 150_000L);
		String reference = reference();
		String approval = JsonPath.read(body(record(officer, refund, transfer(reference, today(), receipt(officer)))),
				"$.approvalId");
		Waiting other = owed(hana, null);
		String again = transfer(reference, today(), receipt(officer));
		refused(record(officer, other, again), 409, "REFERENCE_ALREADY_USED");
		call(approver, "POST", "/approvals/" + approval + "/reject", "{\"version\":0,\"reason\":\"Not on the statement\"}")
			.andExpect(status().isOk());
		read("/refunds/" + refund.id()).andExpect(jsonPath("$.state").value("TO_SEND"));
		record(officer, refund, again).andExpect(status().isOk())
			.andExpect(jsonPath("$.state").value("WAITS_FOR_APPROVAL"));
	}

	@Test
	void whatIsRecordedIsChecked() throws Exception {
		Waiting refund = owed(hana, null);
		String file = receipt(officer);
		String good = transfer(reference(), today(), file);
		for (String bad : List.of(transfer("a", today(), file), transfer("FT<script>", today(), file),
				transfer(reference(), today().plusDays(1), file), transfer(reference(), today().minusDays(1), file),
				transfer(reference(), today(), UUID.randomUUID().toString()),
				transfer(reference(), today(), receipt(new StaffTokens(db, tokens).staff("FINANCE_OFFICER"))),
				good.replace("BANK_TRANSFER", "CASH"))) {
			record(officer, refund, bad).andExpect(status().isBadRequest());
		}
		record(officer, new Waiting(UUID.randomUUID().toString(), null, null, 0), good).andExpect(status().isNotFound());
		record(officer, refund, good).andExpect(status().isOk());

		Waiting second = owed(hana, null);
		refused(record(officer, second, transfer(reference(), today(), file)), 409, "INVALID_STATE");
		refused(record(officer, second, good.replace(file, receipt(officer))), 409, "REFERENCE_ALREADY_USED");
		// Banks and telebirr number their transfers independently of each other.
		record(officer, second, good.replace(file, receipt(officer)).replace("BANK_TRANSFER", "TELEBIRR"))
			.andExpect(status().isOk());
	}

	@RepeatedTest(3)
	void twoPeopleCannotRecordTheSameRefundOrTheSameTransfer() throws Exception {
		Waiting refund = owed(hana, null);
		Waiting other = owed(hana, null);
		long bank = balance(LedgerAccount.BANK);
		Staff colleague = new StaffTokens(db, tokens).staff("FINANCE_OFFICER");
		String one = transfer(reference(), today(), receipt(officer));
		String two = transfer(reference(), today(), receipt(colleague));
		assertThat(together(List.of(() -> outcome(record(officer, refund, one)),
				() -> outcome(record(colleague, refund, two))))).containsExactlyInAnyOrder("200",
						"409 INVALID_STATE");
		assertThat(balance(LedgerAccount.BANK)).isEqualTo(bank - refund.amount());

		Waiting third = owed(hana, null);
		String reference = reference();
		String mine = transfer(reference, today(), receipt(officer));
		String theirs = transfer(reference, today(), receipt(colleague));
		assertThat(together(List.of(() -> outcome(record(officer, other, mine)),
				() -> outcome(record(colleague, third, theirs))))).containsExactlyInAnyOrder("200",
						"409 REFERENCE_ALREADY_USED");
	}

	// ------------------------------------------------------------------------------------------------ reading

	@Test
	void whoWaitsLongestComesFirst() throws Exception {
		Waiting older = owed(hana, null);
		Waiting newer = owed(hana, null);
		String ending = phone(hana).substring(5);
		read("/refunds?query=" + ending).andExpect(jsonPath("$.items[*].id").value(contains(older.id(), newer.id())))
			.andExpect(jsonPath("$.items[0].passenger.phoneMasked").value(endsWith(ending.substring(ending.length() - 2))))
			.andExpect(jsonPath("$.items[0].passenger.phoneMasked").value(not(phone(hana))));
		String page = body(read("/refunds?limit=1&query=" + ending).andExpect(jsonPath("$.items.length()").value(1)));
		read("/refunds?limit=1&query=" + ending + "&cursor=" + JsonPath.read(page, "$.nextCursor"))
			.andExpect(jsonPath("$.items[*].id").value(contains(newer.id())))
			.andExpect(jsonPath("$.nextCursor").doesNotExist());
		String code = newer.code();
		for (String typed : List.of(code, code.toLowerCase(), code.substring(3))) {
			read("/refunds?query=" + typed).andExpect(jsonPath("$.items[*].id").value(hasItem(newer.id())));
		}
		read("/refunds?query=Hana").andExpect(jsonPath("$.items.length()").value(0));
		read("/refunds?cursor=nonsense").andExpect(status().isBadRequest());

		record(older).andExpect(status().isOk());
		record(newer).andExpect(status().isOk());
		read("/refunds?query=" + ending).andExpect(jsonPath("$.items.length()").value(0));
		read("/refunds?status=SENT&query=" + ending)
			.andExpect(jsonPath("$.items[*].id").value(contains(newer.id(), older.id())));
		page = body(read("/refunds?status=SENT&limit=1&query=" + ending));
		read("/refunds?status=SENT&limit=1&query=" + ending + "&cursor=" + JsonPath.read(page, "$.nextCursor"))
			.andExpect(jsonPath("$.items[*].id").value(contains(older.id())));
	}

	@Test
	void theTotalsFollow() throws Exception {
		Waiting refund = owed(hana, null);
		String before = body(read("/refunds/summary").andExpect(jsonPath("$.approvalAbove.amountMinor").value(100_000))
			.andExpect(jsonPath("$.waitingSince").isNotEmpty()));
		int toSend = JsonPath.read(before, "$.toSend");
		int sent = JsonPath.read(before, "$.sentThisMonth");
		int amount = JsonPath.read(before, "$.amountSentThisMonth.amountMinor");
		read("/finance/summary").andExpect(jsonPath("$.refundsToSend").value(toSend));
		record(refund).andExpect(status().isOk());
		read("/refunds/summary").andExpect(jsonPath("$.toSend").value(toSend - 1))
			.andExpect(jsonPath("$.sentThisMonth").value(sent + 1))
			.andExpect(jsonPath("$.amountSentThisMonth.amountMinor").value(amount + refund.amount()));
	}

	@Test
	void everyReadingOfAPhoneNumberIsAudited() throws Exception {
		Waiting refund = owed(hana, null);
		read("/refunds/" + refund.id() + "/contact").andExpect(status().isOk())
			.andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
			.andExpect(jsonPath("$.phone").value(phone(hana)));
		assertThat(audit(refund.id())).containsExactly("REFUND_CONTACT_VIEWED:FINANCE_OFFICER");
		call(approver, "GET", "/refunds/" + refund.id() + "/contact", null).andExpect(status().isForbidden());
		record(approver, refund, transfer(reference(), today(), UUID.randomUUID().toString()))
			.andExpect(status().isForbidden());
		call(new StaffTokens(db, tokens).staff("OPERATIONS_MANAGER"), "GET", "/refunds", null)
			.andExpect(status().isForbidden());
	}

	// ------------------------------------------------------------------------------------------------ around it

	@Test
	void nobodyLeavesBeforeTheirMoneyIsSent() throws Exception {
		Waiting refund = owed(hana, null);
		var leave = post("/v1/me/deletion-request");
		api.send(hana, leave, "").andExpect(status().isConflict()).andExpect(jsonPath("$.open", contains("MONEY_HELD")));
		record(refund).andExpect(status().isOk());
		messages.awaitListeners();
		api.send(hana, post("/v1/me/deletion-request"), "").andExpect(status().isOk());
	}

	@Test
	void theBooksAndTheListAreCompared() throws Exception {
		Waiting refund = owed(hana, null);
		assertThat(checks.run().lastRun().findings()).extracting(Finding::check).doesNotContain(Check.REFUNDS_MATCH_LEDGER);
		db.execute("UPDATE payment.refunds SET amount_minor = amount_minor - 1 WHERE id = ?::uuid", refund.id());
		try {
			assertThat(checks.run().lastRun().findings()).contains(new Finding(Check.REFUNDS_MATCH_LEDGER, 1, 0));
		}
		finally {
			db.execute("UPDATE payment.refunds SET amount_minor = amount_minor + 1 WHERE id = ?::uuid", refund.id());
		}
	}

}
