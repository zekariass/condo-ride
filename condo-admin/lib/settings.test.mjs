import assert from "node:assert/strict";
import { test } from "node:test";

import { auditQuery, breachEntry, breachErrors, breachForm, codeInWords, daysUntil, hasLongNumber, hoursUntil, inColumns, jsonLines, readAuditFilters, wholeWithin } from "./settings.ts";

const ID = "01a2b38d-4332-74ad-b86c-9decf24ae4c6";
const iso = (local) => new Date(`${local}:00+03:00`).toISOString();
const local = (at) => new Date(Date.parse(at) + 3 * 3_600_000).toISOString().slice(0, 16);

test("the audit filter keeps only what can be meant", () => {
  const all = { action: "DRIVER", actorId: ID, targetId: "x", from: "2026-12-01", to: "2026-12-26" };
  assert.deepEqual(readAuditFilters({ ...all, targetId: [" x ", "y"] }), all);
  assert.equal(auditQuery(readAuditFilters(all)), `action=DRIVER&actorId=${ID}&targetId=x&from=2026-12-01&to=2026-12-26`);
  assert.equal(auditQuery(readAuditFilters({ action: "drop", actorId: "me", from: "yesterday", to: "2026-13-40", targetId: " " })), "");
});

test("codes in words", () => {
  assert.equal(codeInWords("RULES_CHANGED"), "Rules changed");
  assert.equal(codeInWords("GEO_ROUTE_PEAK_HOURS_REPLACED"), "Route peak hours replaced");
  assert.equal(codeInWords("STAFF_MFA_RESET"), "Staff authenticator reset");
});

test("any JSON becomes lines", () => {
  assert.deepEqual(jsonLines({ feePercent: 50, roles: [{ role: "ANALYST" }], note: null, list: [] }), [["feePercent", "50"], ["roles.0.role", "ANALYST"], ["note", "—"], ["list", "—"]]);
  assert.deepEqual(jsonLines(undefined), []);
  assert.deepEqual(jsonLines({}), []);
  assert.deepEqual(jsonLines({ on: false }), [["on", "false"]]);
});

test("a value of a rule", () => {
  assert.equal(wholeWithin(" 30 ", 0, 60), 30);
  for (const wrong of ["", "61", "-1", "2.5", "1e1", "ten"]) assert.equal(wholeWithin(wrong, 0, 60), null, wrong);
});

test("an unknown rule is still shown", () => {
  const keys = (rules) => inColumns(rules.map((key) => ({ key }))).map((column) => column.map((r) => r.key));
  assert.deepEqual(keys(["new_one", "ranking", "waiting", "cancellation"]), [["cancellation", "waiting"], ["ranking", "new_one"]]);
});

test("time left", () => {
  assert.equal(daysUntil("2026-12-28", "2026-12-26"), 2);
  assert.equal(daysUntil("2026-12-20", "2026-12-26"), -6);
  const now = Date.parse("2026-12-26T10:00:00Z");
  assert.equal(hoursUntil("2026-12-28T15:40:00Z", now), 53);
  assert.equal(hoursUntil("2026-12-26T10:20:00Z", now), 0);
  assert.equal(hoursUntil("2026-12-26T09:50:00Z", now), -1);
  assert.equal(hoursUntil("2026-12-26T06:30:00Z", now), -3);
});

test("phone and ID numbers are recognised", () => {
  for (const text of ["call 0911234567", "+251 911 234 567", "123456789012"]) assert.equal(hasLongNumber(text), true, text);
  for (const text of ["14 drivers", "SC-7F2KD on 26 Dec 2026", "2026-12-26 10:20"]) assert.equal(hasLongNumber(text), false, text);
});

test("a breach closes only when everything is on record", () => {
  const now = Date.parse("2026-12-26T10:00:00Z");
  const form = { ...breachForm(null, "2026-12-25T16:40", local), whatHappened: "File sent to the wrong address", affected: "14 drivers" };
  assert.deepEqual(breachErrors(form, false, now, iso), {});
  assert.deepEqual(breachErrors(form, true, now, iso), { measures: "closing", authority: "closing", people: "closing" });
  const done = { ...form, measures: "Deleted", authority: { how: "TOLD", at: "2026-12-25T18:00", why: "left over" }, people: { how: "NOT_NEEDED", at: "", why: "Nobody read it" } };
  assert.deepEqual(breachErrors(done, true, now, iso), {});
  const entry = breachEntry(done, iso);
  assert.deepEqual([entry.authorityToldAt, entry.authorityNotTold, entry.peopleToldAt, entry.peopleNotTold], ["2026-12-25T15:00:00.000Z", undefined, undefined, "Nobody read it"]);
  assert.deepEqual(breachForm(entry, "", local), { ...done, authority: { ...done.authority, why: "" } });
});

test("what is wrong with a breach", () => {
  const now = Date.parse("2026-12-26T10:00:00Z");
  const form = breachForm(null, "2026-12-26T14:00", local);
  assert.deepEqual(breachErrors({ ...form, affected: "0911234567" }, false, now, iso), { knownSince: "future", whatHappened: "needed", affected: "number" });
  const told = (at) => breachErrors({ ...form, knownSince: "2026-12-25T10:00", whatHappened: "x", affected: "y", authority: { how: "TOLD", at, why: "" } }, false, now, iso).authority;
  assert.equal(told("2026-12-25T09:00"), "early");
  assert.equal(told("2026-12-26T13:30"), "future");
  assert.equal(told(""), "needed");
  assert.equal(told("2026-12-25T10:00"), undefined);
});
