import assert from "node:assert/strict";
import { test } from "node:test";

import { axis, csvCell, dayCount, filterQuery, growth, peakNow, peakRuns, rangeError, readFilters, reportCsv, routeState } from "./reports.ts";

const TODAY = "2026-12-26";
const birr = (n) => ({ amountMinor: n * 100, currency: "ETB" });

test("a report starts with this month", () => {
  assert.deepEqual(readFilters({}, TODAY), { from: "2026-12-01", to: TODAY, communityId: undefined, vehicleCategory: undefined, time: "ALL" });
  assert.equal(readFilters({ to: "2026-11-10" }, TODAY).from, "2026-11-01");
  assert.equal(readFilters({ time: "NIGHT" }, TODAY).time, "ALL");
  const all = readFilters({ from: "2026-12-02", to: "2026-12-03", communityId: "c", vehicleCategory: "CAR", time: "PEAK" }, TODAY);
  assert.equal(filterQuery(all), "from=2026-12-02&to=2026-12-03&communityId=c&vehicleCategory=CAR&time=PEAK");
  assert.equal(filterQuery(readFilters({ communityId: "" }, TODAY)), "from=2026-12-01&to=2026-12-26");
});

test("days", () => {
  assert.equal(dayCount("2026-12-26", "2026-12-26"), 1);
  assert.equal(rangeError("2026-09-26", TODAY, TODAY, "REPORT"), null);
  assert.equal(rangeError("2026-09-25", TODAY, TODAY, "REPORT"), "long");
  assert.equal(rangeError("2026-12-19", TODAY, TODAY, "POSITIONS"), "long");
  assert.equal(rangeError("2026-12-20", TODAY, TODAY, "POSITIONS"), null);
  assert.equal(rangeError("2026-12-20", "2026-12-27", TODAY, "TRIPS"), "future");
  assert.equal(rangeError("2026-12-20", "2026-12-19", TODAY, "TRIPS"), "order");
  assert.equal(rangeError("", TODAY, TODAY, "TRIPS"), "missing");
  assert.equal(rangeError("yesterday", TODAY, TODAY, "TRIPS"), "missing");
});

test("growth", () => {
  assert.equal(growth(109, 100), 9);
  assert.equal(growth(0, 4), -100);
  assert.equal(growth(5, 0), null);
});

test("the axis has whole steps and reaches the highest bar", () => {
  assert.deepEqual(axis(0), [0, 1, 2]);
  assert.deepEqual(axis(3), [0, 1, 2, 3]);
  assert.deepEqual(axis(5), [0, 2, 4, 6]);
  assert.deepEqual(axis(100), [0, 50, 100]);
  assert.deepEqual(axis(101), [0, 50, 100, 150]);
  assert.deepEqual(axis(45), [0, 25, 50]);
  for (let n = 1; n < 3000; n++) assert.ok(axis(n).at(-1) >= n && Number.isInteger(axis(n)[1]), String(n));
});

test("peak hours next to each other are one band", () => {
  const hours = [0, 1, 1, 0, 1].map((n) => ({ peak: !!n }));
  assert.deepEqual(peakRuns(hours), [{ start: 1, length: 2 }, { start: 4, length: 1 }]);
  const rows = [
    { start: "2026-12-26T03:30:00Z", end: "2026-12-26T06:00:00Z" },
    { start: "2026-12-26T03:30:00Z", end: "2026-12-26T06:30:00Z" },
    { start: "2026-12-26T14:00:00Z", end: "2026-12-26T16:30:00Z" },
  ];
  const at = (time) => peakNow(rows, Date.parse(`2026-12-26T${time}:00Z`));
  assert.deepEqual(at("05:00"), { until: "2026-12-26T06:30:00Z" });
  assert.deepEqual(at("07:00"), { from: "2026-12-26T14:00:00Z" });
  assert.equal(at("17:00"), null);
});

test("the state of a route", () => {
  const state = (trips, seatFillPercent, peopleFoundNone) => routeState({ trips, seatFillPercent, peopleFoundNone });
  assert.equal(state(0, undefined, 9), "NO_TRIPS");
  assert.equal(state(4, 60, 3), "HIGH_DEMAND");
  assert.equal(state(4, 60, 2), "HEALTHY");
  assert.equal(state(4, 90, 0), "HIGH_DEMAND");
  assert.equal(state(4, 49, undefined), "LOW_FILL");
});

test("the file of a report", () => {
  assert.equal(csvCell("=1+1"), "'=1+1");
  assert.equal(csvCell('A "b", c'), '"A ""b"", c"');
  assert.equal(csvCell(-5), "-5");
  const figures = { trips: 2, tripsCompleted: 1, tripsCalledOff: 0, passengers: 3, joinedOnTheWay: 1, noShows: 0, bookingsCancelled: 0, seatsOffered: 8, seatsFree: 5, seatFillPercent: 38, fares: birr(300), averageFare: birr(100), commission: birr(30), driverEarnings: birr(270), peopleLooking: 4, peopleFoundNone: 0 };
  const lines = reportCsv({ from: "2026-12-01", to: TODAY, total: figures, routes: [{ code: "R-12", nameEn: "Ayat, Meskel", direction: "OUTBOUND", figures }] }).split("\r\n");
  assert.equal(lines.length, 4);
  assert.ok(lines[0].startsWith("\uFEFFfrom,to,route_code"));
  assert.equal(lines[1], '2026-12-01,2026-12-26,R-12,"Ayat, Meskel",OUTBOUND,2,1,0,3,1,0,0,8,5,38,,300.00,100.00,30.00,270.00,4,0');
  assert.ok(lines[2].startsWith("2026-12-01,2026-12-26,ALL,,,2,"));
  assert.equal(lines[0].split(",").length, lines[2].split(",").length);
});
