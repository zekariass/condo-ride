"use server";

import { refresh } from "next/cache";

import { addSupportNote, answerSupportCase, closeSupportCase, getSupportCaseChat, getSupportContacts, getSupportSummary, listSupportCases, moveSupportCase, takeSupportCase } from "@/lib/admin-api";
import { toActionError, type ActionError } from "@/lib/api";
import type { ReportedChat, SupportClosing, SupportContacts, SupportPage, SupportQuery, SupportSummary, SupportTopic } from "@/lib/api-types-m7";

import type { ActionResult } from "./routes";

type Result<T> = { ok: true; data: T } | ActionError;

/** A11. The API checks the role and the team on every call, tells the user and writes the audit log. */

async function read<T>(work: () => Promise<T>): Promise<Result<T>> {
  try {
    return { ok: true, data: await work() };
  } catch (err) {
    return toActionError(err);
  }
}

async function change(work: () => Promise<unknown>): Promise<ActionResult> {
  try {
    await work();
  } catch (err) {
    return toActionError(err);
  }
  refresh();
  return { ok: true };
}

export async function supportSummaryAction(): Promise<Result<SupportSummary>> {
  return read(getSupportSummary);
}

export async function supportCasesAction({ status, desk, mine }: SupportQuery, cursor: string): Promise<Result<SupportPage>> {
  return read(() => listSupportCases({ status, desk, mine: !!mine }, String(cursor)));
}

export async function supportContactsAction(id: string): Promise<Result<SupportContacts>> {
  return read(() => getSupportContacts(String(id)));
}

export async function supportChatAction(id: string): Promise<Result<ReportedChat[]>> {
  return read(() => getSupportCaseChat(String(id)));
}

export async function takeSupportCaseAction(id: string): Promise<ActionResult> {
  return change(() => takeSupportCase(String(id)));
}

export async function answerSupportCaseAction(id: string, text: string): Promise<ActionResult> {
  return change(() => answerSupportCase(String(id), String(text)));
}

export async function addSupportNoteAction(id: string, text: string): Promise<ActionResult> {
  return change(() => addSupportNote(String(id), String(text)));
}

export async function moveSupportCaseAction(id: string, topic: SupportTopic): Promise<ActionResult> {
  return change(() => moveSupportCase(String(id), topic));
}

export async function closeSupportCaseAction(id: string, closing: SupportClosing): Promise<ActionResult> {
  return change(() => closeSupportCase(String(id), { outcome: closing.outcome, note: String(closing.note) }));
}
