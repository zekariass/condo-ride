"use server";

import { refresh } from "next/cache";

import { addDataBreach, addDataRequest, answerDataRequest, changeDataBreach, changeRule, listAuditLog, listDataBreaches, listDataRequests, listRuleVersions } from "@/lib/admin-api";
import { toActionError, type ActionError } from "@/lib/api";
import type { AuditPage, DataBreachChange, DataBreachEntry, DataBreachPage, DataRequestAnswer, DataRequestPage, NewDataRequest, RuleChange, RuleVersion } from "@/lib/api-types-m7f";
import { readAuditFilters, type AuditFilters } from "@/lib/settings";

/** Server Actions of the settings pages. The API checks the role and the values on every call. */

type Answer<T> = { ok: true; data: T } | ActionError;

async function read<T>(load: () => Promise<T>): Promise<Answer<T>> {
  try {
    return { ok: true, data: await load() };
  } catch (err) {
    return toActionError(err);
  }
}

/** The page also reloads after a refusal that another person's change caused, so that it shows what counts now. */
async function change(send: () => Promise<unknown>): Promise<{ ok: true } | ActionError> {
  try {
    await send();
  } catch (err) {
    const refusal = toActionError(err);
    if (refusal.code === "INVALID_STATE") refresh();
    return refusal;
  }
  refresh();
  return { ok: true };
}

export async function changeRuleAction(key: string, body: RuleChange) {
  return change(() => changeRule(String(key), body));
}

export async function ruleVersionsAction(key: string): Promise<Answer<RuleVersion[]>> {
  return read(() => listRuleVersions(String(key)));
}

export async function auditLogAction(filters: AuditFilters, cursor: string): Promise<Answer<AuditPage>> {
  return read(() => listAuditLog(readAuditFilters(filters), String(cursor)));
}

export async function dataRequestsAction(open: boolean, cursor: string): Promise<Answer<DataRequestPage>> {
  return read(() => listDataRequests(open === true, String(cursor)));
}

export async function addDataRequestAction(body: NewDataRequest, key: string) {
  return change(() => addDataRequest(body, key));
}

export async function answerDataRequestAction(requestId: string, body: DataRequestAnswer, key: string) {
  return change(() => answerDataRequest(String(requestId), body, key));
}

export async function dataBreachesAction(cursor: string): Promise<Answer<DataBreachPage>> {
  return read(() => listDataBreaches(String(cursor)));
}

export async function addDataBreachAction(body: DataBreachEntry, key: string) {
  return change(() => addDataBreach(body, key));
}

export async function changeDataBreachAction(breachId: string, body: DataBreachChange) {
  return change(() => changeDataBreach(String(breachId), body));
}
