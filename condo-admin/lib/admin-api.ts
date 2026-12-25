import "server-only";

import { cache } from "react";

import { api } from "./api";
import type {
  Community,
  CreateRouteRequest,
  LoginResponse,
  MfaEnrolResponse,
  NewPlace,
  PatchRouteRequest,
  Place,
  PlaceAlias,
  PlacePage,
  PlacePatch,
  PlaceQuery,
  RouteDetail,
  RouteLocationInput,
  RoutePreview,
  RouteStatus,
  RouteSummary,
  RouteVersion,
  ServiceWindow,
  ServiceWindowInput,
  Staff,
  StaffSession,
} from "./api-types";

const A = "/admin/v1";

// ---------- Staff auth ----------

export const staffAuth = {
  login: (email: string, password: string) =>
    api<LoginResponse>("POST", `${A}/auth/login`, { body: { email, password }, anonymous: true }),
  enrol: (mfaToken: string) => api<MfaEnrolResponse>("POST", `${A}/auth/mfa/enrol`, { body: { mfaToken }, anonymous: true }),
  confirmEnrol: (mfaToken: string, code: string) =>
    api<StaffSession>("POST", `${A}/auth/mfa/enrol/confirm`, { body: { mfaToken, code }, anonymous: true }),
  verify: (mfaToken: string, code: string) =>
    api<StaffSession>("POST", `${A}/auth/mfa/verify`, { body: { mfaToken, code }, anonymous: true }),
  logout: () => api<void>("POST", `${A}/auth/logout`),
};

/** The signed-in staff member, once per request. Staff tokens last 8 h with no refresh; a 401 goes to /login. */
export const getMe = cache(() => api<Staff>("GET", `${A}/me`));

// ---------- Geo ----------

export const listCommunities = cache(() => api<Community[]>("GET", `${A}/communities`));

export function searchPlaces(q: PlaceQuery) {
  return api<PlacePage>("GET", `${A}/places`, { query: q });
}

export const getPlace = cache((id: string) => api<Place>("GET", `${A}/places/${encodeURIComponent(id)}`));

/**
 * A new place cannot start with `pickupAllowed: true`: create it, record the compliance check, then turn pickup on
 * with updatePlace (A04 · Places).
 */
export function createPlace(body: NewPlace & { pickupAllowed: false }) {
  return api<Place>("POST", `${A}/places`, { body });
}

export function checkPlaceCompliance(id: string, note?: string) {
  return api<Place>("POST", `${A}/places/${encodeURIComponent(id)}/compliance-check`, { body: { note } });
}

/** 409 INVALID_STATE (with a `detail`) when an active route version needs the place or its pickup. */
export function updatePlace(id: string, body: PlacePatch) {
  return api<Place>("PATCH", `${A}/places/${encodeURIComponent(id)}`, { body });
}

/** Replaces the whole alias set. */
export function replacePlaceAliases(id: string, aliases: PlaceAlias[]) {
  return api<Place>("PUT", `${A}/places/${encodeURIComponent(id)}/aliases`, { body: aliases });
}

export const listRoutes = cache((communityId?: string, status?: RouteStatus) =>
  api<RouteSummary[]>("GET", `${A}/routes`, { query: { communityId, status } }),
);

export const getRoute = cache((id: string) => api<RouteDetail>("GET", `${A}/routes/${encodeURIComponent(id)}`));

export const listRouteVersions = cache((id: string) =>
  api<RouteVersion[]>("GET", `${A}/routes/${encodeURIComponent(id)}/versions`),
);

export function createRoute(body: CreateRouteRequest) {
  return api<RouteSummary>("POST", `${A}/routes`, { body });
}

export function patchRoute(id: string, body: PatchRouteRequest) {
  return api<RouteSummary>("PATCH", `${A}/routes/${encodeURIComponent(id)}`, { body });
}

export function createRouteVersion(id: string, locations: RouteLocationInput[]) {
  return api<RouteDetail>("POST", `${A}/routes/${encodeURIComponent(id)}/versions`, { body: { locations } });
}

export function previewRoute(locations: RouteLocationInput[]) {
  return api<RoutePreview>("POST", `${A}/routes/preview`, { body: { locations } });
}

export function setReverseRoute(id: string, reverseRouteId: string | null) {
  return api<RouteSummary>("PUT", `${A}/routes/${encodeURIComponent(id)}/reverse`, { body: { reverseRouteId } });
}

export function setServiceWindows(id: string, windows: ServiceWindowInput[]) {
  return api<ServiceWindow[]>("PUT", `${A}/routes/${encodeURIComponent(id)}/service-windows`, { body: windows });
}
