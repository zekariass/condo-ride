"use server";

import { refresh } from "next/cache";
import { redirect } from "next/navigation";

import {
  createRoute,
  createRouteVersion,
  patchRoute,
  previewRoute,
  searchPlaces,
  setReverseRoute,
  setServiceWindows,
} from "@/lib/admin-api";
import { toActionError, type ActionError } from "@/lib/api";
import { problemMessage, t } from "@/lib/strings";
import { ROUTE_CODE_PATTERN } from "@/lib/api-types";
import type {
  DirectionType,
  PatchRouteRequest,
  Place,
  RouteLocationInput,
  RoutePreview,
  RouteStatus,
  ServiceWindow,
} from "@/lib/api-types";

/**
 * Server Actions for A03. The backend authorises the staff token and writes the audit log on every call; these
 * actions shape the input, turn problems into form state and re-render the page after a change.
 */

export type ActionResult<T = undefined> = ({ ok: true } & (T extends undefined ? object : { data: T })) | ActionError;

const DIRECTIONS: DirectionType[] = ["OUTBOUND", "RETURN", "OTHER"];
const STATUSES: RouteStatus[] = ["DRAFT", "ACTIVE", "PAUSED", "RETIRED"];
const HHMM = /^([01]\d|2[0-3]):[0-5]\d$/;

const str = (form: FormData, key: string) => String(form.get(key) ?? "").trim();

function cleanLocations(raw: unknown): RouteLocationInput[] {
  if (!Array.isArray(raw)) return [];
  return raw.map((l) => ({
    placeId: String((l as RouteLocationInput).placeId),
    pickupAllowed: Boolean((l as RouteLocationInput).pickupAllowed),
    dropoffAllowed: Boolean((l as RouteLocationInput).dropoffAllowed),
  }));
}

export async function createRouteAction(_prev: ActionResult | null, form: FormData): Promise<ActionResult> {
  const direction = str(form, "directionType") as DirectionType;
  const code = str(form, "code").toUpperCase();
  if (!ROUTE_CODE_PATTERN.test(code)) {
    return { ok: false, code: "VALIDATION_FAILED", message: problemMessage({ code: "VALIDATION_FAILED", status: 400 }), fieldErrors: { code: t.routes.create.codeInvalid } };
  }
  let id: string;
  try {
    // A duplicate code comes back as 409 INVALID_STATE with errors [{field: "code"}], shown on the field.
    const route = await createRoute({
      code,
      nameEn: str(form, "nameEn"),
      nameAm: str(form, "nameAm"),
      originCommunityId: str(form, "originCommunityId") || undefined,
      directionType: DIRECTIONS.includes(direction) ? direction : "OUTBOUND",
    });
    id = route.id;
  } catch (err) {
    return toActionError(err);
  }
  redirect(`/routes/${encodeURIComponent(id)}`);
}

export async function updateRouteDetailsAction(routeId: string, _prev: ActionResult | null, form: FormData): Promise<ActionResult> {
  const body: PatchRouteRequest = {};
  for (const key of ["nameEn", "nameAm"] as const) if (form.has(key)) body[key] = str(form, key);
  const direction = str(form, "directionType") as DirectionType;
  if (DIRECTIONS.includes(direction)) body.directionType = direction;
  try {
    await patchRoute(routeId, body);
  } catch (err) {
    return toActionError(err);
  }
  refresh();
  return { ok: true };
}

export async function setRouteStatusAction(routeId: string, status: RouteStatus): Promise<ActionResult> {
  if (!STATUSES.includes(status)) return { ok: false, code: "VALIDATION_FAILED", message: "Unknown status." };
  try {
    await patchRoute(routeId, { status });
  } catch (err) {
    return toActionError(err);
  }
  refresh();
  return { ok: true };
}

export async function previewRouteAction(locations: RouteLocationInput[]): Promise<ActionResult<RoutePreview>> {
  try {
    return { ok: true, data: await previewRoute(cleanLocations(locations)) };
  } catch (err) {
    return toActionError(err);
  }
}

export async function saveRouteVersionAction(routeId: string, locations: RouteLocationInput[]): Promise<ActionResult<{ version: number | null }>> {
  let version: number | null;
  try {
    const route = await createRouteVersion(routeId, cleanLocations(locations));
    version = route.currentVersion?.version ?? null;
  } catch (err) {
    return toActionError(err);
  }
  refresh();
  return { ok: true, data: { version } };
}

export async function searchPlacesAction(query: string): Promise<ActionResult<Place[]>> {
  try {
    const page = await searchPlaces({ query: query.trim().slice(0, 80), status: "ACTIVE", limit: 8 });
    return { ok: true, data: page.items };
  } catch (err) {
    return toActionError(err);
  }
}

export async function setReverseRouteAction(routeId: string, _prev: ActionResult | null, form: FormData): Promise<ActionResult> {
  const reverse = str(form, "reverseRouteId");
  try {
    await setReverseRoute(routeId, reverse || null);
  } catch (err) {
    return toActionError(err);
  }
  refresh();
  return { ok: true };
}

export async function saveServiceWindowsAction(routeId: string, windows: ServiceWindow[]): Promise<ActionResult> {
  const clean = (Array.isArray(windows) ? windows : [])
    .map((w) => ({ weekday: Number(w.weekday), start: String(w.start), end: String(w.end) }))
    .filter((w) => w.weekday >= 1 && w.weekday <= 7 && HHMM.test(w.start) && HHMM.test(w.end));
  try {
    await setServiceWindows(routeId, clean);
  } catch (err) {
    return toActionError(err);
  }
  refresh();
  return { ok: true };
}
