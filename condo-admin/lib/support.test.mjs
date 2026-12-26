import assert from "node:assert/strict";
import { test } from "node:test";

import { supportHref, waited } from "./support.ts";

test("how long somebody waits", () => {
  const now = "2026-12-28T05:00:00Z";
  assert.equal(waited("2026-12-28T05:00:02Z", now), "under 1 min");
  assert.equal(waited("2026-12-28T04:18:00Z", now), "42 min");
  assert.equal(waited("2026-12-28T01:10:00Z", now), "3 h");
  assert.equal(waited("2026-12-25T05:00:00Z", now), "3 days");
});

test("the address of a list", () => {
  assert.equal(supportHref({ status: "OPEN" }), "/support");
  assert.equal(supportHref({ status: "CLOSED", desk: "SAFETY", mine: true }), "/support?status=CLOSED&team=SAFETY&mine=1");
  assert.equal(supportHref({ status: "CLOSED", query: "SC-7KQ2M" }), "/support?query=SC-7KQ2M");
});
