"use server";

import { refresh } from "next/cache";
import { redirect } from "next/navigation";

import { checkPlaceCompliance, createPlace, replacePlaceAliases, searchPlaces, updatePlace } from "@/lib/admin-api";
import { toActionError, type ActionError } from "@/lib/api";
import type { NewPlace, Place, PlaceAlias, PlacePage, PlacePatch, PlaceQuery, PlaceStatus, PlaceType } from "@/lib/api-types";

/**
 * Server Actions for A04 Places. The backend checks the staff role, validates and writes the audit log; these
 * actions shape input and turn problems into form state. Pickup follows the order the API enforces: create
 * without pickup → record the compliance check → PATCH pickup on.
 */

export type PlaceResult<T = undefined> = ({ ok: true } & (T extends undefined ? object : { data: T })) | ActionError;

const TYPES: PlaceType[] = ["HUB", "LANDMARK", "DESTINATION", "STOP"];
const STATUSES: PlaceStatus[] = ["DRAFT", "ACTIVE", "SUSPENDED", "RETIRED"];
const LANGS: PlaceAlias["lang"][] = ["en", "am", "am-Latn"];
const PAGE_SIZE = 20;

export type PlaceFilters = { query?: string; type?: PlaceType; communityId?: string; status?: PlaceStatus };

function cleanFilters(f: PlaceFilters): PlaceQuery {
  return {
    query: f.query?.trim().slice(0, 100) || undefined,
    type: f.type && TYPES.includes(f.type) ? f.type : undefined,
    communityId: f.communityId || undefined,
    status: f.status && STATUSES.includes(f.status) ? f.status : undefined,
  };
}

/** One page of the list ("Load more" passes the previous page's nextCursor). */
export async function listPlacesAction(filters: PlaceFilters, cursor?: string): Promise<PlaceResult<PlacePage>> {
  try {
    return { ok: true, data: await searchPlaces({ ...cleanFilters(filters), cursor: cursor || undefined, limit: PAGE_SIZE }) };
  } catch (err) {
    return toActionError(err);
  }
}

/** Editable fields of the details form, as the browser sends them. */
export type PlaceInput = {
  type: PlaceType;
  communityId: string;
  status: PlaceStatus;
  nameEn: string;
  nameAm: string;
  instructionsEn: string;
  instructionsAm: string;
  subcity: string;
  woreda: string;
  lat: number;
  lng: number;
  dropoffAllowed: boolean;
};

const text = (v: unknown) => String(v ?? "").trim();
const optional = (v: unknown) => text(v) || undefined;

export async function createPlaceAction(input: PlaceInput, aliases: PlaceAlias[]): Promise<PlaceResult> {
  const body: NewPlace & { pickupAllowed: false } = {
    type: TYPES.includes(input.type) ? input.type : "STOP",
    communityId: optional(input.communityId),
    status: STATUSES.includes(input.status) ? input.status : "ACTIVE",
    nameEn: text(input.nameEn),
    nameAm: text(input.nameAm),
    instructionsEn: optional(input.instructionsEn),
    instructionsAm: optional(input.instructionsAm),
    subcity: optional(input.subcity),
    woreda: optional(input.woreda),
    location: { lat: Number(input.lat), lng: Number(input.lng) },
    // The API refuses a new place with pickup: the compliance check comes first.
    pickupAllowed: false,
    dropoffAllowed: true,
    aliases: cleanAliases(aliases),
  };
  let id: string;
  try {
    id = (await createPlace(body)).id;
  } catch (err) {
    return toActionError(err);
  }
  redirect(`/places/${encodeURIComponent(id)}?created=1`);
}

/** Sends only the fields that changed; an empty string clears an optional text. */
export async function updatePlaceAction(id: string, patch: PlacePatch): Promise<PlaceResult<Place>> {
  const body: PlacePatch = {};
  if (patch.type && TYPES.includes(patch.type)) body.type = patch.type;
  if (patch.status && STATUSES.includes(patch.status)) body.status = patch.status;
  // "" clears the community (the place becomes city-wide); absent leaves it as it is.
  if (typeof patch.communityId === "string") body.communityId = patch.communityId.trim();
  for (const key of ["nameEn", "nameAm", "instructionsEn", "instructionsAm", "subcity", "woreda"] as const) {
    if (patch[key] != null) body[key] = text(patch[key]);
  }
  if (patch.location) body.location = { lat: Number(patch.location.lat), lng: Number(patch.location.lng) };
  if (typeof patch.pickupAllowed === "boolean") body.pickupAllowed = patch.pickupAllowed;
  if (typeof patch.dropoffAllowed === "boolean") body.dropoffAllowed = patch.dropoffAllowed;
  try {
    const place = await updatePlace(id, body);
    refresh();
    return { ok: true, data: place };
  } catch (err) {
    return toActionError(err);
  }
}

/** The audited REG-04 statement. The browser must send `confirmed`, from the checkbox in the dialog. */
export async function checkComplianceAction(id: string, note: string, confirmed: boolean): Promise<PlaceResult<Place>> {
  if (confirmed !== true) return { ok: false, code: "CONFIRMATION_REQUIRED", message: "Tick the statement to confirm the check." };
  try {
    const place = await checkPlaceCompliance(id, text(note).slice(0, 500) || undefined);
    refresh();
    return { ok: true, data: place };
  } catch (err) {
    return toActionError(err);
  }
}

function cleanAliases(aliases: PlaceAlias[]): PlaceAlias[] {
  return (Array.isArray(aliases) ? aliases : [])
    .map((a) => ({ alias: text(a.alias), lang: LANGS.includes(a.lang) ? a.lang : "en" }))
    .filter((a) => a.alias);
}

/** PUT replaces the whole set. */
export async function replaceAliasesAction(id: string, aliases: PlaceAlias[]): Promise<PlaceResult<Place>> {
  try {
    const place = await replacePlaceAliases(id, cleanAliases(aliases));
    refresh();
    return { ok: true, data: place };
  } catch (err) {
    return toActionError(err);
  }
}
