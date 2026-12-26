"use server";

import { refresh } from "next/cache";

import {
  changeRewardProgramme,
  createRewardProgramme,
  discardRewardProgramme,
  listGivenRewards,
  requestRewardBudget,
  requestRewardStart,
  requestRewardTakeBack,
  updateRewardProgramme,
} from "@/lib/admin-api";
import { toActionError, type ActionError } from "@/lib/api";
import type { GivenPage, RewardProgrammeInput } from "@/lib/api-types-m7c";
import { REASON_MAX, REASON_MIN } from "@/lib/payments";
import { t } from "@/lib/strings";

/**
 * A12. The API checks the roles and every term, and writes the audit log. `key` is the idempotency key of one attempt
 * (components/payments/use-submission.ts).
 */

type Done = { ok: true } | ActionError;
type Data<T> = { ok: true; data: T } | ActionError;

/** What is on the screen is out of date after these. */
const OUT_OF_DATE = ["INVALID_STATE", "PRECONDITION_FAILED", "NOT_FOUND"];

async function write(call: () => Promise<unknown>): Promise<Done> {
  try {
    await call();
  } catch (err) {
    const e = toActionError(err);
    if (OUT_OF_DATE.includes(e.code)) refresh();
    return e;
  }
  refresh();
  return { ok: true };
}

/** {@link write} with a reason, which everything that changes a running programme needs. */
async function because(text: unknown, call: (reason: string) => Promise<unknown>): Promise<Done> {
  const reason = String(text ?? "").trim();
  if (reason.length < REASON_MIN || reason.length > REASON_MAX) {
    const message = t.payments.form.reasonLength;
    return { ok: false, code: "VALIDATION_FAILED", message, fieldErrors: { reason: message } };
  }
  return write(() => call(reason));
}

export async function givenRewardsAction(programmeId: string, cursor: string): Promise<Data<GivenPage>> {
  try {
    return { ok: true, data: await listGivenRewards(String(programmeId), String(cursor)) };
  } catch (err) {
    return toActionError(err);
  }
}

/** @returns the id of the draft; the page then goes there */
export async function createProgrammeAction(input: RewardProgrammeInput, key: string): Promise<Data<string>> {
  try {
    return { ok: true, data: (await createRewardProgramme(input, String(key))).programme.id };
  } catch (err) {
    return toActionError(err);
  }
}

export async function updateProgrammeAction(id: string, version: number, input: RewardProgrammeInput): Promise<Data<string>> {
  try {
    return { ok: true, data: (await updateRewardProgramme(String(id), Number(version), input)).programme.id };
  } catch (err) {
    return toActionError(err);
  }
}

/** Without a refresh: the page of the draft is left at once, and would no longer be found. */
export async function discardProgrammeAction(id: string): Promise<Done> {
  try {
    await discardRewardProgramme(String(id));
    return { ok: true };
  } catch (err) {
    return toActionError(err);
  }
}

export async function changeProgrammeAction(id: string, change: "pause" | "resume" | "end", reason: string): Promise<Done> {
  return because(reason, (text) => changeRewardProgramme(String(id), change === "pause" || change === "resume" ? change : "end", text));
}

export async function requestStartAction(id: string, version: number, reason: string, key: string): Promise<Done> {
  return because(reason, (text) => requestRewardStart(String(id), Number(version), text, String(key)));
}

export async function requestBudgetAction(id: string, budgetMinor: number, reason: string, key: string): Promise<Done> {
  return because(reason, (text) => requestRewardBudget(String(id), Number(budgetMinor), text, String(key)));
}

export async function requestTakeBackAction(givenId: string, reason: string, key: string): Promise<Done> {
  return because(reason, (text) => requestRewardTakeBack(String(givenId), text, String(key)));
}
