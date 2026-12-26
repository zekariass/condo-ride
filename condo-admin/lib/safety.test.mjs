import assert from "node:assert/strict";
import { test } from "node:test";

import { ago, alarm, coordinates } from "./safety.ts";

test("how old something is", () => {
  const now = "2026-12-28T05:00:00Z";
  assert.equal(ago("2026-12-28T04:59:50Z", now), "10 seconds ago");
  assert.equal(ago("2026-12-28T04:58:01Z", now), "1 min ago");
  assert.equal(ago("2026-12-28T01:10:00Z", now), "3 h ago");
  assert.equal(ago("2026-12-20T05:00:00Z", now), "8 days ago");
  // A phone or server clock that is a little ahead.
  assert.equal(ago("2026-12-28T05:00:03Z", now), "0 seconds ago");
});

test("the red bar", () => {
  assert.equal(alarm({ open: 1 }, 0), "waiting");
  // What was known stays while the API does not answer.
  assert.equal(alarm({ open: 1 }, 5), "waiting");
  assert.equal(alarm({ open: 0 }, 1), null);
  assert.equal(alarm({ open: 0 }, 2), "blind");
  assert.equal(alarm(null, 2), "blind");
});

test("coordinates can be read out on the phone", () => {
  assert.equal(coordinates({ lat: 9.019341, lng: 38.8 }), "9.01934, 38.80000");
});
