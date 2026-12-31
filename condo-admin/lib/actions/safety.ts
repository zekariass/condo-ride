"use server";

import { refresh } from "next/cache";

import { addIncidentNote, closeIncident, getIncidentChat, getIncidentContacts, getIncidentSummary, listIncidents, takeIncident } from "@/lib/admin-api";
import { toActionError, type ActionError } from "@/lib/api";
import type { IncidentClosing, IncidentContacts, IncidentPage, IncidentSummary, ReportedChat } from "@/lib/api-types-m7";

import type { ActionResult } from "./routes";

type Result<T> = { ok: true; data: T } | ActionError;

/** A10. The API checks the role on every call, keeps the history and writes the audit log. */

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

export async function incidentSummaryAction(): Promise<Result<IncidentSummary>> {
  return read(getIncidentSummary);
}

export async function closedIncidentsAction(cursor: string): Promise<Result<IncidentPage>> {
  return read(() => listIncidents(true, String(cursor)));
}

export async function incidentContactsAction(id: string): Promise<Result<IncidentContacts>> {
  return read(() => getIncidentContacts(String(id)));
}

export async function incidentChatAction(id: string): Promise<Result<ReportedChat[]>> {
  return read(() => getIncidentChat(String(id)));
}

export async function takeIncidentAction(id: string): Promise<ActionResult> {
  return change(() => takeIncident(String(id)));
}

export async function addIncidentNoteAction(id: string, note: string): Promise<ActionResult> {
  return change(() => addIncidentNote(String(id), String(note)));
}

export async function closeIncidentAction(id: string, closing: IncidentClosing): Promise<ActionResult> {
  return change(() => closeIncident(String(id), { outcome: closing.outcome, note: String(closing.note) }));
}
