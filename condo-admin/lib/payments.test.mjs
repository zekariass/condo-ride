// Run with `npm test`. Node strips the types itself, so this needs no test packages.
import assert from "node:assert/strict";
import { test } from "node:test";

import { formatMinor, inputMinor, parseHundredths } from "./money.ts";
import { addisDay, afterPayment, daysBetween, endOfAddisDay, isDay, isReference, lastOverrideDay, normaliseReference, parseRides, sniffType, statusNow } from "./payments.ts";

test("typed amounts become exact santim", () => {
  const good = {
    "600": 60000,
    " 600 ": 60000,
    "0.29": 29,
    "1.15": 115,
    "4.35": 435,
    "8.2": 820,
    "1,040": 104000,
    "1,250.05": 125005,
    "1,000,000.1": 100000010,
    "9999999.99": 999999999,
    "0": 0,
    "0.01": 1,
    "007": 700,
  };
  for (const [text, minor] of Object.entries(good)) assert.equal(parseHundredths(text), minor, text);
});

test("anything unclear is refused, never rounded", () => {
  const bad = ["", " ", ".", "1.", ".5", "1.005", "0.001", "-5", "+5", "1e3", "1E3", "0x10", "Infinity", "NaN", "1,50", "45,50", "1,0000", "10,00,000", ",100", "1 000", "1\u00a0000", "1.000,50", "1..2", "1.2.3", "600 ETB", "\u0661\u0662", "\uff11\uff12", "12345678", "99999999999999999999", "5\n6"];
  for (const text of bad) assert.equal(parseHundredths(text), null, JSON.stringify(text));
});

test("every santim value from 0 to 20,000 survives a round trip", () => {
  for (let n = 0; n <= 20_000; n++) {
    assert.equal(parseHundredths(inputMinor(n)), n);
    assert.equal(parseHundredths(formatMinor(n)), n);
  }
});

test("trip limits", () => {
  assert.equal(parseRides(" 12 "), 12);
  assert.equal(parseRides("100"), 100);
  for (const text of ["", "0", "000", "101", "1.5", "-1", "1e1", "ten"]) assert.equal(parseRides(text), null, text);
});

test("days in Addis Ababa", () => {
  // 21:30 UTC is already the next day in Addis Ababa.
  const late = Date.parse("2026-12-24T21:30:00Z");
  assert.equal(addisDay(late), "2026-12-25");
  assert.equal(addisDay(late, -60), "2026-10-26");
  assert.equal(endOfAddisDay("2026-12-30"), "2026-12-30T20:59:59.000Z");
  assert.equal(addisDay(Date.parse(endOfAddisDay("2026-12-30"))), "2026-12-30");
  for (const now of [late, Date.parse("2026-12-24T20:59:59Z"), Date.parse("2026-12-24T21:00:00Z"), Date.parse("2028-02-01T12:00:00Z")]) {
    const limit = now + 30 * 86_400_000;
    assert.ok(Date.parse(endOfAddisDay(lastOverrideDay(now))) <= limit);
    assert.ok(Date.parse(endOfAddisDay(addisDay(Date.parse(endOfAddisDay(lastOverrideDay(now))), 1))) >= limit);
  }
  assert.ok(isDay("2028-02-29"));
  for (const day of ["2026-02-30", "2026-13-01", "25/12/2026", "", "2026-1-1"]) assert.equal(isDay(day), false, day);
});

test("transaction numbers", () => {
  assert.equal(normaliseReference(" ft 26359\tabc1 "), "FT26359ABC1");
  for (const text of ["FT26359ABC1", "A/1", "9KD2L0QX", "A.B_C#D-E", "A".repeat(64)]) assert.ok(isReference(text), text);
  for (const text of ["", "AB", "A".repeat(65), "ft1234", "FT 123", "FT:123", "\u1230\u1231\u1232", "FT123\n"]) assert.equal(isReference(text), false, JSON.stringify(text));
});

test("files are known by their content", () => {
  const bytes = (s) => new TextEncoder().encode(s);
  assert.equal(sniffType(new Uint8Array([0xff, 0xd8, 0xff, 0xe0])), "image/jpeg");
  assert.equal(sniffType(new Uint8Array([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a])), "image/png");
  assert.equal(sniffType(bytes("%PDF-1.7")), "application/pdf");
  for (const s of ["", "<svg xmlns", "<html>", "GIF89a", "%PD"]) assert.equal(sniffType(bytes(s)), null, s);
});

test("a request past its expiry counts as expired before the job runs", () => {
  const a = { status: "PENDING", expiresAt: "2026-12-25T10:00:00Z" };
  assert.equal(statusNow(a, Date.parse("2026-12-25T09:59:59Z")), "PENDING");
  assert.equal(statusNow(a, Date.parse("2026-12-25T10:00:00Z")), "EXPIRED");
  assert.equal(statusNow({ ...a, status: "EXECUTED" }, Date.parse("2027-01-01T00:00:00Z")), "EXECUTED");
});

test("what a payment leaves", () => {
  const p = { outstanding: 104000, unsettledRides: 9, maxRides: 10, maxOutstanding: 100000, state: "RESTRICTED" };
  assert.deepEqual(afterPayment(p, [3600, 11200, 10800], 60000), { owed: 44000, prepaid: 0, cash: "again" });
  assert.deepEqual(afterPayment(p, [], 4000), { owed: 100000, prepaid: 0, cash: "paused" });
  assert.deepEqual(afterPayment(p, [], 4001), { owed: 99999, prepaid: 0, cash: "again" });
  assert.deepEqual(afterPayment(p, [], 120000), { owed: 0, prepaid: 16000, cash: "again" });
  // Paused by the number of trips: the money only counts when it closes whole trips.
  const trips = { outstanding: 50000, unsettledRides: 10, maxRides: 10, maxOutstanding: 100000, state: "RESTRICTED" };
  assert.deepEqual(afterPayment(trips, [5000, 5000], 4999), { owed: 45001, prepaid: 0, cash: "paused" });
  assert.deepEqual(afterPayment(trips, [5000, 5000], 5000), { owed: 45000, prepaid: 0, cash: "again" });
  assert.deepEqual(afterPayment({ ...trips, unsettledRides: 13 }, [5000, 5000], 20000), { owed: 30000, prepaid: 0, cash: null });
  assert.equal(afterPayment({ ...trips, state: "OK" }, [5000], 5000).cash, null);
});

test("days of waiting change at midnight in Addis Ababa", () => {
  const at = (iso) => Date.parse(iso);
  assert.equal(daysBetween(at("2026-12-30T15:42:00Z"), at("2026-12-30T20:59:00Z")), 0);
  assert.equal(daysBetween(at("2026-12-30T15:42:00Z"), at("2026-12-30T21:01:00Z")), 1);
  assert.equal(daysBetween(at("2026-12-30T22:00:00Z"), at("2027-01-02T05:00:00Z")), 2);
  assert.equal(daysBetween(at("2026-12-30T15:42:00Z"), at("2026-12-30T15:41:00Z")), 0);
});
