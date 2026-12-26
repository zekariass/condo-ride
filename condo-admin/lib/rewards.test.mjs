import assert from "node:assert/strict";
import { test } from "node:test";

import { inputMinor, parseHundredths } from "./money.ts";
import { emptyForm, formOf, inputOf, share, runsDry, stateOf } from "./rewards.ts";

const TODAY = "2026-12-26";
const check = (change, kind = "CASH_REWARD") => inputOf({ ...emptyForm(kind, TODAY), nameEn: "Weekly", nameAm: "ሳምንታዊ", budget: "15,000", threshold: "20", ...change }, TODAY, parseHundredths);
const birr = (n) => ({ amountMinor: n * 100, currency: "ETB" });

test("money for drivers", () => {
  const { input, errors } = check({ amount: "300", percent: "10", validDays: "5", friendAmount: "x" });
  assert.equal(errors, null);
  assert.deepEqual(input.amount, birr(300));
  assert.deepEqual([input.metric, input.threshold, input.period, input.minRiders, input.stackable], ["COMPLETED_RIDES", 20, "WEEKLY", 1, true]);
  // The API refuses what does not belong to the kind.
  for (const field of ["percent", "validDays", "friendAmount", "maxAmount", "freeJourneys", "perPersonCap"]) assert.equal(input[field], undefined, field);
});

test("free journeys need their number, their limit and their days", () => {
  assert.deepEqual(Object.keys(check({}, "COMMISSION_FREE_JOURNEY").errors), ["maxAmount", "freeJourneys", "validDays"]);
  const { input } = check({ maxAmount: "60", freeJourneys: "5", validDays: "30" }, "COMMISSION_FREE_JOURNEY");
  assert.deepEqual([input.maxAmount, input.freeJourneys, input.validDays, input.amount], [birr(60), 5, 30, undefined]);
  assert.deepEqual(check({ maxAmount: "60", freeJourneys: "5", validDays: "30", budget: "299" }, "COMMISSION_FREE_JOURNEY").errors, { budget: { code: "notEnough" } });
});

test("money back is an amount or a part of the fare", () => {
  const fixed = check({ amount: "5", percent: "10", maxAmount: "50" }, "CASHBACK").input;
  assert.deepEqual([fixed.amount, fixed.percent, fixed.maxAmount, fixed.metric, fixed.threshold, fixed.stackable], [birr(5), undefined, undefined, undefined, undefined, undefined]);
  const part = check({ amount: "5", percent: "10", maxAmount: "50", ofFare: true, perPersonCap: "200" }, "CASHBACK").input;
  assert.deepEqual([part.amount, part.percent, part.maxAmount, part.perPersonCap], [undefined, 10, birr(50), birr(200)]);
});

test("invitations reward both, everywhere", () => {
  const { input } = check({ amount: "50", friendAmount: "30", threshold: "1", peakOnly: true, routeIds: ["r"], vehicleCategories: ["CAR"] }, "REFERRAL");
  assert.deepEqual([input.friendAmount, input.peakOnly, input.routeIds, input.vehicleCategories, input.threshold], [birr(30), false, [], [], 1]);
  assert.deepEqual(check({ amount: "50", friendAmount: "30", threshold: "51", budget: "79" }, "REFERRAL").errors, { threshold: { code: "count", max: 50 }, budget: { code: "notEnough" } });
});

test("what cannot be sent", () => {
  const { errors } = check({ nameAm: " ", threshold: "2.5", amount: "20,001", budget: "", startsOn: "", endsOn: "2026-12-25" });
  assert.deepEqual(Object.keys(errors).sort(), ["amount", "budget", "endsOn", "nameAm", "startsOn", "threshold"]);
  assert.deepEqual(check({ amount: "300", startsOn: "2027-01-10", endsOn: "2027-01-09" }).errors, { endsOn: { code: "endsBefore" } });
});

test("a draft comes back into the form as it was", () => {
  const { input } = check({ percent: "10", maxAmount: "50.50", ofFare: true, endsOn: "2027-01-31" }, "CASHBACK");
  const form = formOf({ ...input, routes: [], vehicleCategories: [], stackable: true }, inputMinor);
  assert.deepEqual([form.ofFare, form.percent, form.maxAmount, form.amount, form.endsOn, form.budget], [true, "10", "50.50", "", "2027-01-31", "15000"]);
  assert.deepEqual(inputOf(form, TODAY, parseHundredths).input, input);
});

test("where a programme stands", () => {
  const state = (p) => stateOf({ status: "ACTIVE", outOfBudget: false, waitingForApproval: false, startsOn: TODAY, ...p }, TODAY);
  assert.equal(state({}), "RUNNING");
  assert.equal(state({ startsOn: "2026-12-27" }), "NOT_YET");
  assert.equal(state({ status: "PAUSED" }), "PAUSED");
  assert.equal(state({ status: "PAUSED", outOfBudget: true }), "NO_BUDGET");
  assert.equal(state({ status: "DRAFT", waitingForApproval: true }), "WAITING");
});

test("a share in whole percent", () => {
  assert.equal(share(0, 100), 0);
  assert.equal(share(1, 1000), 1);
  assert.equal(share(999, 1000), 99);
  assert.equal(share(1000, 1000), 100);
  assert.equal(share(-50, 100), -50);
  assert.equal(share(5, 0), 0);
});

test("the budget no longer covers the next reward", () => {
  const dry = (p) => runsDry({ kind: "CASH_REWARD", status: "ACTIVE", budget: birr(100), budgetUsed: birr(50), amount: birr(50), ...p });
  assert.equal(dry({}), false);
  assert.equal(dry({ budgetUsed: birr(51) }), true);
  assert.equal(dry({ budgetUsed: birr(100), status: "PAUSED" }), false);
  assert.equal(dry({ kind: "COMMISSION_FREE_JOURNEY", amount: undefined, maxAmount: birr(20), freeJourneys: 3 }), true);
  assert.equal(dry({ kind: "REFERRAL", amount: birr(30), friendAmount: birr(21) }), true);
  assert.equal(dry({ kind: "CASHBACK", amount: undefined, maxAmount: birr(50) }), false);
});
