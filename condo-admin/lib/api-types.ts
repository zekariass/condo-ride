/**
 * Admin API contract (`/admin/v1`): friendly names over the types generated from `../api/openapi.json`.
 *
 * `lib/api-schema.d.ts` is generated: run `npm run api:types` after an API change and fix what the compiler flags.
 * Only Problem is written by hand, because problem bodies are not in the OpenAPI document.
 *
 * Conventions (API specification §1): fields with no value are omitted from responses, not sent as `null`, so
 * optional members are `?:`. Points are `{lat, lng}`; route geometry is a GeoJSON LineString with `[lng, lat]`
 * coordinates; timestamps are UTC ISO-8601 strings; service-window times are local "HH:mm" (Africa/Addis_Ababa);
 * weekday 1 = Monday … 7 = Sunday.
 */

import type { components, operations } from "./api-schema";

type S = components["schemas"];

// ---------- Problems (RFC 9457) ----------

export type FieldError = { field: string; message: string };

export type Problem = {
  type?: string;
  title?: string;
  status: number;
  code: string;
  detail?: string;
  correlationId?: string;
  errors?: FieldError[];
  /** MFA_INVALID: 0 means the mfaToken is now dead. */
  attemptsRemaining?: number;
  /** RATE_LIMITED. */
  retryAfterSeconds?: number;
};

// ---------- Staff auth ----------

export type LoginRequest = S["StaffLoginRequest"];
export type LoginResponse = S["StaffMfaChallenge"];
export type MfaEnrolResponse = S["StaffMfaEnrolment"];
export type MfaCodeRequest = S["StaffMfaCodeRequest"];
export type StaffRole = S["StaffRoleAssignment"];
export type StaffScopeType = StaffRole["scopeType"];
export type Staff = S["StaffProfile"];
export type StaffSession = S["StaffSession"];

// ---------- Geo ----------

export type LatLng = S["LatLng"];
/** GeoJSON LineString; coordinates are `[lng, lat]`. */
export type LineString = S["LineGeometry"];

export type Community = S["Community"];
export type CommunityStatus = Community["status"];

export type Place = S["Place"];
export type PlaceType = Place["type"];
export type PlaceStatus = Place["status"];
export type PlaceAlias = S["PlaceAlias"];
export type NewPlace = S["NewPlace"];
export type PlacePatch = S["PlacePatch"];

export type PlaceQuery = NonNullable<operations["adminListPlaces"]["parameters"]["query"]>;

export type PlacePage = S["CursorPagePlace"];

// ---------- Routes ----------

export type RouteSummary = S["RouteSummary"];
export type RouteDetail = S["RouteDetail"];
export type DirectionType = RouteSummary["directionType"];
export type RouteStatus = RouteSummary["status"];
export type RouteVersionSummary = S["RouteVersionSummary"];
export type RouteVersion = S["RouteVersion"];
export type RoutingSource = RouteVersionSummary["routingSource"];
export type RouteLocation = S["RouteLocation"];
export type ServiceWindow = S["ServiceWindow"];
export type ServiceWindowInput = S["ServiceWindowInput"];

export type CreateRouteRequest = S["NewRoute"];
export type PatchRouteRequest = S["RoutePatch"];
export type RouteLocationInput = S["RouteLocationInput"];
export type CreateRouteVersionRequest = S["NewRouteVersion"];
export type RoutePreviewRequest = S["RoutePreviewRequest"];
export type RoutePreview = S["RoutePreview"];
export type SetReverseRouteRequest = S["RouteReverse"];

/** Route codes, as the API validates them. */
export const ROUTE_CODE_PATTERN = /^[A-Z0-9][A-Z0-9-]{1,19}$/;
