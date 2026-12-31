// Run with `npm test`. Node strips the types itself, so this needs no test packages.
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { test } from "node:test";

import { am } from "./content/am.ts";
import { en } from "./content/en.ts";
import { am as legalAm } from "./legal/am.ts";
import { en as legalEn } from "./legal/en.ts";
import { APPLIES_FROM, VERSIONS } from "./legal/versions.ts";
import { PAYMENT_RETURN } from "./payment-return.ts";
import { longDay } from "./shared-trip.ts";
import { birr, byDirection, highlights } from "./routes.ts";

/** Names, list lengths and `{values}`, without the words. */
function shape(part) {
  if (typeof part === "string") return [...part.matchAll(/\{(\w+)\}/g)].map((match) => match[1]).sort();
  if (Array.isArray(part)) return part.map(shape);
  return Object.fromEntries(Object.entries(part).map(([key, value]) => [key, shape(value)]));
}

const words = (part) => (typeof part === "string" ? [part] : Object.values(part).flatMap(words));

test("both languages have the same pages, lists and values", () => {
  assert.deepEqual(shape(am), shape(en));
  assert.deepEqual(shape(legalAm), shape(legalEn));
  assert.deepEqual(shape(PAYMENT_RETURN.am), shape(PAYMENT_RETURN.en));
});

test("numbers in the terms and the privacy policy are the same in both languages", () => {
  const numbers = (texts) => words(texts).map((text) => (text.match(/\d+/g) ?? []).sort());
  assert.deepEqual(numbers(legalAm), numbers(legalEn));
});

test("no text is left in the other language", () => {
  const ethiopic = /[ሀ-፼]/;
  const names = new Set(["Condo Ride", "App Store", "Google Play"]);
  for (const text of words({ ...en, otherLanguage: "" }).concat(words(legalEn))) assert.doesNotMatch(text, ethiopic);
  for (const text of words({ ...am, otherLanguage: "ሀ" }).concat(words(legalAm))) if (!names.has(text)) assert.match(text, ethiopic);
});

test("the pages show the versions that people agree to in the app", () => {
  const config = readFileSync(new URL("../../condo-backend-api/src/main/resources/application.yaml", import.meta.url), "utf8");
  for (const name of ["terms", "privacy"]) assert.equal(config.match(new RegExp(`${name}-version: "([^"]+)"`))?.[1], VERSIONS[name], name);
  const from = (name) => config.match(new RegExp(`^    ${name}-change:\\s*\\{?\\s*from: (\\S+?),?\\s`, "m"))?.[1];
  for (const name of ["terms", "privacy"]) assert.equal(from(name), APPLIES_FROM[name], `${name}: the first day it applies`);
});

test("a day is written out in both languages", () => {
  assert.equal(longDay("2027-03-01", "en"), "1 March 2027");
  assert.match(longDay("2027-03-01", "am"), /2027/);
});

test("numbers in the texts are those of the service", () => {
  const config = readFileSync(new URL("../../condo-backend-api/src/main/resources/application.yaml", import.meta.url), "utf8");
  const setting = (name) => config.match(new RegExp(`\\s${name}: (.+)`))?.[1];
  const say = (texts, title) => words(texts.find((section) => section.title === title)).join(" ");
  assert.match(say(legalEn.terms, "Cancelling"), new RegExp(`${setting("free-until-minutes")} minutes`));
  assert.equal(setting("fee-percent"), "50", "the terms say half");
  assert.equal(setting("grace-periods"), "{ CAR: 3m, MINIVAN: 3m, MINIBUS: 5m }", "the terms say 3 and 5 minutes");
  const kept = say(legalEn.privacy, "How long we keep it");
  assert.match(kept, new RegExp(`vehicle went: ${parseInt(setting("trail-retention"))} days`));
  assert.match(kept, new RegExp(`Searches: ${parseInt(setting("search-retention"))} days`));
  assert.match(kept, new RegExp(`Links to a trip: ${parseInt(setting("link-retention"))} days`));
  const days = parseInt(setting("time-to-change-mind"));
  assert.match(kept, new RegExp(`account you delete: ${days} days`));
  assert.match(words(en.deleteAccount.steps).join(" "), new RegExp(`within ${days} days`));
  assert.match(kept, new RegExp(`call for help: ${parseInt(setting("text-retention"))} days`));
});

test("routes by direction, home into the city first", () => {
  const route = (code, direction) => ({ code, direction, nameEn: code, nameAm: code, minutes: 40, stops: [] });
  const routes = [route("R-1", "RETURN"), route("R-2", "OTHER"), route("R-3", "OUTBOUND"), route("R-4", "OUTBOUND")];
  assert.deepEqual(byDirection(routes).map(([direction, list]) => [direction, list.map((one) => one.code)]), [
    ["OUTBOUND", ["R-3", "R-4"]],
    ["RETURN", ["R-1"]],
    ["OTHER", ["R-2"]],
  ]);
  assert.deepEqual(highlights(routes, 3).map((one) => one.code), ["R-3", "R-4", "R-1"]);
  assert.deepEqual(byDirection([]), []);
});

test("birr", () => {
  assert.equal(birr(4500), "45");
  assert.equal(birr(4550), "45.50");
  assert.equal(birr(123_405), "1,234.05");
});
