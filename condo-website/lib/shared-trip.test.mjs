// Run with `npm test`. Node strips the types itself, so this needs no test packages.
import assert from "node:assert/strict";
import { test } from "node:test";

import { clock, fill, moment, readTrip, TEXTS } from "./shared-trip.ts";

test("times in Addis Ababa, wherever the reader is", () => {
  assert.equal(clock("2026-12-28T04:20:00Z", "en"), "07:20");
  assert.equal(clock("2026-12-28T04:20:00Z", "am"), "ጠዋት 1:20 (07:20)");
  assert.equal(clock("2026-12-28T09:05:00Z", "am"), "ከሰዓት 6:05 (12:05)");
  assert.equal(clock("2026-12-28T21:30:00Z", "am"), "ሌሊት 6:30 (00:30)");
  assert.equal(clock("2026-12-28T15:00:00Z", "am"), "ማታ 12:00 (18:00)");
});

test("the day, unless it is today in Addis Ababa", () => {
  assert.equal(moment("2026-12-28T04:20:00Z", "2026-12-27T21:30:00Z", "en"), "07:20");
  assert.equal(moment("2026-12-28T04:20:00Z", "2026-12-27T20:30:00Z", "en"), "Mon 28 Dec, 07:20");
  assert.match(moment("2026-12-28T04:20:00Z", "2026-12-26T18:00:00Z", "am"), /^ሰኞ.*28.*07:20\)$/);
});

test("both languages say the same things with the same values", () => {
  const values = (text) => [...text.matchAll(/\{(\w+)\}/g)].map((m) => m[1]).sort();
  assert.deepEqual(Object.keys(TEXTS.am), Object.keys(TEXTS.en));
  for (const key of Object.keys(TEXTS.en)) assert.deepEqual(values(TEXTS.am[key]), values(TEXTS.en[key]), key);
  assert.equal(fill("{name} at {time}", { name: "Hana" }), "Hana at {time}");
});

test("only a 404 ends the page; everything else is asked again", async (t) => {
  const signal = new AbortController().signal;
  const answers = { gone: 404, busy: 429, broken: 500 };
  t.mock.method(globalThis, "fetch", async (url) => {
    const status = answers[String(url).split("/").pop()];
    if (!status) throw new TypeError("offline");
    return new Response("{}", { status });
  });
  assert.equal(await readTrip("gone", signal), "gone");
  assert.equal(await readTrip("busy", signal), "failed");
  assert.equal(await readTrip("broken", signal), "failed");
  assert.equal(await readTrip("offline", signal), "failed");
});
