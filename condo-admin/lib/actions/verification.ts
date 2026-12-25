"use server";

import { refresh } from "next/cache";

import {
  approveDocument,
  approveVehicle,
  driverAction,
  linkVehicleDriver,
  listDrivers,
  listVehicles,
  rejectDocument,
  revokeVehicleDriver,
  vehicleAction,
  viewDocument,
  type DriverAction,
} from "@/lib/admin-api";
import { toActionError, type ActionError } from "@/lib/api";
import {
  DRIVER_STATUSES,
  VEHICLE_STATUSES,
  type DocumentView,
  type DriverPage,
  type DriverStatus,
  type VehiclePage,
  type VehicleStatus,
} from "@/lib/api-types-m2";
import { t } from "@/lib/strings";

/**
 * Server Actions for A02 driver approvals and A05 vehicles. The API checks the role (VERIFICATION_OFFICER decides;
 * OPERATIONS_MANAGER reads, suspends, reinstates), the status and the audit trail; these actions shape input.
 *
 * After a change the page re-renders with fresh data (`refresh()`). On 409 INVALID_STATE someone else changed the
 * record first: the page is refreshed too and the form shows the API's `detail`.
 */

export type Result<T = undefined> = ({ ok: true } & (T extends undefined ? object : { data: T })) | ActionError;

const PAGE_SIZE = 25;
const REASON_MAX = 1000;

const reasonError = (message: string, field = "reason"): ActionError => ({ ok: false, code: "REQUIRED", message, fieldErrors: { [field]: message } });

async function run(call: () => Promise<unknown>): Promise<Result> {
  try {
    await call();
  } catch (err) {
    const e = toActionError(err);
    if (e.code === "INVALID_STATE" || e.code === "NOT_FOUND") refresh();
    return e;
  }
  refresh();
  return { ok: true };
}

// ---------- lists ----------

export async function listDriversAction(status: string | undefined, query: string, cursor?: string): Promise<Result<DriverPage>> {
  try {
    const s = DRIVER_STATUSES.includes(status as DriverStatus) ? (status as DriverStatus) : undefined;
    return { ok: true, data: await listDrivers({ status: s, query: query.trim().slice(0, 100) || undefined, cursor, limit: PAGE_SIZE }) };
  } catch (err) {
    return toActionError(err);
  }
}

export async function listVehiclesAction(status: string | undefined, query: string, cursor?: string): Promise<Result<VehiclePage>> {
  try {
    const s = VEHICLE_STATUSES.includes(status as VehicleStatus) ? (status as VehicleStatus) : undefined;
    return { ok: true, data: await listVehicles({ status: s, query: query.trim().slice(0, 100) || undefined, cursor, limit: PAGE_SIZE }) };
  } catch (err) {
    return toActionError(err);
  }
}

// ---------- drivers ----------

const NEEDS_TEXT: Partial<Record<DriverAction, "note" | "reason">> = {
  "request-changes": "note",
  reject: "reason",
  suspend: "reason",
};

export async function driverActionAction(driverId: string, action: DriverAction, text?: string): Promise<Result> {
  const field = NEEDS_TEXT[action];
  const value = (text ?? "").trim().slice(0, REASON_MAX);
  if (field && !value) return reasonError(field === "note" ? t.verification.noteRequired : t.verification.reasonRequired, field);
  return run(() => driverAction(driverId, action, field ? { [field]: value } : undefined));
}

// ---------- documents ----------

/**
 * A fresh signed link for the viewer. It is returned to the browser only: nothing stores it, and it is not put in
 * a URL of this app. Every call is audited by the API, so the viewer asks once per opening.
 */
export async function viewDocumentAction(documentId: string): Promise<Result<DocumentView>> {
  try {
    return { ok: true, data: await viewDocument(documentId) };
  } catch (err) {
    return toActionError(err);
  }
}

const DATE = /^\d{4}-\d{2}-\d{2}$/;

export async function approveDocumentAction(documentId: string, expiresOn: string, expiryRequired: boolean): Promise<Result> {
  const date = expiresOn.trim();
  if (expiryRequired && !DATE.test(date)) {
    return { ok: false, code: "REQUIRED", message: t.documents.expiryRequired, fieldErrors: { expiresOn: t.documents.expiryRequired } };
  }
  return run(() => approveDocument(documentId, date || undefined));
}

export async function rejectDocumentAction(documentId: string, reason: string): Promise<Result> {
  const value = reason.trim().slice(0, REASON_MAX);
  if (!value) return reasonError(t.verification.reasonRequired);
  return run(() => rejectDocument(documentId, value));
}

// ---------- vehicles ----------

export async function approveVehicleAction(vehicleId: string, seats: number): Promise<Result> {
  if (!Number.isInteger(seats) || seats < 1 || seats > 60) {
    return { ok: false, code: "REQUIRED", message: t.vehicles.seatsInvalid, fieldErrors: { passengerSeats: t.vehicles.seatsInvalid } };
  }
  return run(() => approveVehicle(vehicleId, seats));
}

export async function vehicleActionAction(vehicleId: string, action: "reject" | "suspend" | "reinstate", reason?: string): Promise<Result> {
  if (action === "reinstate") return run(() => vehicleAction(vehicleId, action));
  const value = (reason ?? "").trim().slice(0, 500);
  if (!value) return reasonError(t.verification.reasonRequired);
  return run(() => vehicleAction(vehicleId, action, value));
}

const UUIDISH = /^[A-Za-z0-9-]{1,64}$/;

export async function linkVehicleDriverAction(vehicleId: string, driverId: string, reason: string): Promise<Result> {
  const id = driverId.trim();
  const value = reason.trim().slice(0, 500);
  const errors: Record<string, string> = {};
  if (!UUIDISH.test(id)) errors.driverId = t.vehicles.driverIdInvalid;
  if (!value) errors.reason = t.verification.reasonRequired;
  if (Object.keys(errors).length) return { ok: false, code: "REQUIRED", message: Object.values(errors)[0], fieldErrors: errors };
  return run(() => linkVehicleDriver(vehicleId, id, value));
}

export async function revokeVehicleDriverAction(vehicleId: string, driverId: string, reason: string): Promise<Result> {
  const value = reason.trim().slice(0, 500);
  if (!value) return reasonError(t.verification.reasonRequired);
  return run(() => revokeVehicleDriver(vehicleId, driverId, value));
}
