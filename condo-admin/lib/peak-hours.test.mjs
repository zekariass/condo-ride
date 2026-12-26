// Run with `npm test`. Node strips the types itself, so this needs no test packages.
import assert from "node:assert/strict";
import { test } from "node:test";

import { addisDayAhead, daysOfBits, daysText, describeHours, rowErrors, toRows, toWindows } from "./peak-hours.ts";

const on = (days, start, end) => [...days].map((day) => ({ weekday: Number(day), start, end }));

test("weekdays in words", () => {
  assert.equal(daysText([1, 2, 3, 4, 5]), "Mon – Fri");
  assert.equal(daysText([5, 1, 3]), "Mon, Wed, Fri");
  assert.equal(daysText([6, 7]), "Sat, Sun");
  assert.equal(daysText([1, 2, 3, 6]), "Mon – Wed, Sat");
  assert.equal(daysText([1, 2, 3, 4, 5, 6, 7]), "Every day");
  assert.deepEqual(daysOfBits(0b0010101), [1, 3, 5]);
});

test("days with the same times go together", () => {
  const usual = [...on("12345", "17:00", "19:30"), ...on("12345", "06:30", "09:00")];
  assert.equal(describeHours(usual), "Mon – Fri 06:30–09:00, 17:00–19:30");
  assert.equal(describeHours([...on("12345", "17:00", "19:30"), ...on("6", "13:00", "15:00")]), "Mon – Fri 17:00–19:30 · Sat 13:00–15:00");
  assert.equal(describeHours([]), "");
});

test("rows say the same as the windows", () => {
  const windows = [...on("12345", "06:30", "09:00"), ...on("67", "09:00", "11:00"), ...on("135", "17:00", "19:00")];
  const rows = toRows(windows);
  assert.deepEqual(rows.map((r) => r.days), ["12345", "1", "3", "5", "67"]);
  const key = (w) => `${w.weekday} ${w.start}`;
  assert.deepEqual(toWindows(rows).map(key), windows.map(key).sort());
  assert.deepEqual(toRows(on("1234567", "06:00", "08:00")).map((r) => r.days), ["1234567"]);
});

test("wrong and overlapping rows are named", () => {
  assert.deepEqual(rowErrors([{ days: "1", start: "09:00", end: "09:00" }, { days: "2", start: "", end: "09:00" }]), { 0: "range", 1: "range" });
  assert.deepEqual(rowErrors([{ days: "12345", start: "06:30", end: "09:00" }, { days: "3", start: "08:00", end: "10:00" }]), { 1: "overlap" });
  assert.deepEqual(rowErrors([{ days: "12345", start: "06:30", end: "09:00" }, { days: "12345", start: "09:00", end: "10:00" }, { days: "67", start: "07:00", end: "08:00" }]), {});
});

test("the day changes at midnight in Addis Ababa", () => {
  assert.equal(addisDayAhead(Date.parse("2026-12-31T20:59:59Z"), 0), "2026-12-31");
  assert.equal(addisDayAhead(Date.parse("2026-12-31T21:00:00Z"), 0), "2027-01-01");
  assert.equal(addisDayAhead(Date.parse("2026-12-31T20:00:00Z"), 2), "2027-01-02");
});
