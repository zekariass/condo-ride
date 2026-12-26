import "server-only";

/**
 * In-memory stand-in for the admin API, used only by `CONDO_API_MOCK=1 npm run dev` (see lib/config.ts; a
 * production build can never reach this module). It follows lib/api-types.ts so the pages can be smoke-tested
 * before the backend lands. State lives on globalThis so hot reloads keep it; restart the dev server to reset.
 *
 * Like the API, it omits fields with no value instead of sending `null`, answers 201 to creates, and keeps the
 * staff-auth and route rules of the backend (StaffSignIn, RouteService).
 *
 * Sign-in: the staff accounts live in m2.ts (password `dev-password`: admin@ Platform admin, officer@ Verification
 * officer, ops@ Operations manager, new@ enrols first, temp@ with `temporary-pass-1` must change it;
 * disabled@condoride.et → ACCOUNT_DISABLED); rate@condoride.et → RATE_LIMITED. The finance accounts are in m3a.ts. The TOTP code is 123456. The real
 * backend's local account (admin@condoride.local / condo-ride-local-admin, enrols on first sign-in) works too.
 */
import { randomUUID } from "node:crypto";

import type {
  Community,
  CreateRouteRequest,
  FieldError,
  LatLng,
  LineString,
  PatchRouteRequest,
  Place,
  RouteDetail,
  RouteLocation,
  RouteLocationInput,
  RoutePreview,
  RouteStatus,
  RouteSummary,
  RouteVersion,
  ServiceWindow,
  Staff,
  StaffSession,
} from "../api-types";
import type { RawResponse } from "../api";
import { haversineM } from "../geo";
import { accountById, findAccount, handleM2, profileOf } from "./m2";
import { handleM3a } from "./m3a";
import { handleM3c } from "./m3c";
import { handleM4 } from "./m4";
import { handleM5 } from "./m5";
import { handleM7 } from "./m7";
import { handleM7b } from "./m7b";
import { handleM7c } from "./m7c";
import { handleM7d } from "./m7d";
import { handleM7f } from "./m7f";
import { empty, invalid, ok, problem } from "./util";

const CODE = "123456";
const MFA_ATTEMPTS = 5;

type StoredRoute = Omit<RouteDetail, "stopCount">;

type MockState = {
  communities: Community[];
  places: Place[];
  routes: StoredRoute[];
  mfa: Map<string, { email: string; attempts: number; expiresAt: number; pendingSecret: boolean; dead: boolean }>;
  /** Access token → staff id (lib/mock/m2.ts holds the accounts). */
  sessions: Map<string, string>;
  /** Older versions per route id (the current one lives on the route). */
  versions: Map<string, RouteVersion[]>;
};

function place(
  id: string,
  type: Place["type"],
  communityId: string | undefined,
  nameEn: string,
  nameAm: string,
  location: LatLng,
  extra: Partial<Place> = {},
): Place {
  return {
    id,
    type,
    communityId,
    nameEn,
    nameAm,
    location,
    pickupAllowed: true,
    dropoffAllowed: true,
    complianceCheckedAt: "2026-12-01T07:00:00Z",
    status: "ACTIVE",
    aliases: [],
    ...extra,
  };
}

function seed(): MockState {
  const communities: Community[] = [
    {
      id: "c-ayat",
      slug: "ayat",
      nameEn: "Ayat",
      nameAm: "አያት",
      subcity: "Yeka",
      woreda: "13",
      centroid: { lat: 9.0215, lng: 38.887 },
      status: "ACTIVE",
      membershipMode: "OPEN",
    },
    {
      id: "c-cmc",
      slug: "cmc",
      nameEn: "CMC",
      nameAm: "ሲኤምሲ",
      subcity: "Yeka",
      woreda: "08",
      centroid: { lat: 9.019, lng: 38.846 },
      status: "ACTIVE",
      membershipMode: "OPEN",
    },
  ];
  const places: Place[] = [
    place("p-ayat-gate2", "HUB", "c-ayat", "Ayat Gate 2", "አያት በር 2", { lat: 9.0222, lng: 38.8901 }, {
      instructionsEn: "Wait by the guard house at Gate 2.",
      aliases: [{ alias: "Ayat Condominium", lang: "en" }],
    }),
    place("p-ayat-square", "STOP", "c-ayat", "Ayat Square", "አያት አደባባይ", { lat: 9.0178, lng: 38.8755 }),
    place("p-cmc-gate", "HUB", "c-cmc", "CMC Condominium Gate", "ሲኤምሲ ኮንዶሚኒየም በር", { lat: 9.0215, lng: 38.844 }),
    place("p-cmc-michael", "STOP", "c-cmc", "CMC Michael", "ሲኤምሲ ሚካኤል", { lat: 9.0186, lng: 38.8475 }),
    place("p-megenagna", "LANDMARK", undefined, "Megenagna", "መገናኛ", { lat: 9.0199, lng: 38.8008 }, {
      aliases: [{ alias: "Megenagna Square", lang: "en" }],
    }),
    place("p-meskel", "DESTINATION", undefined, "Meskel Square (Stadium)", "መስቀል አደባባይ", { lat: 9.0106, lng: 38.7613 }, {
      aliases: [{ alias: "Stadium", lang: "en" }, { alias: "ስታዲየም", lang: "am" }],
    }),
    place("p-bole", "DESTINATION", undefined, "Bole Medhanialem", "ቦሌ መድኃኔዓለም", { lat: 8.9952, lng: 38.7869 }, {
      pickupAllowed: false,
      aliases: [{ alias: "Bole Medhane Alem", lang: "am-Latn" }],
    }),
    // Created recently: no compliance check yet, so no pickup (a new place cannot start with pickup on).
    place("p-piassa", "DESTINATION", undefined, "Piassa", "ፒያሳ", { lat: 9.0357, lng: 38.7524 }, {
      pickupAllowed: false,
      complianceCheckedAt: undefined,
    }),
    // Enough places for more than one page of the A04 list (20 per page).
    ...([
      ["p-4kilo", "LANDMARK", "4 Kilo", "አራት ኪሎ", 9.0331, 38.7613, "Arat Kilo"],
      ["p-6kilo", "LANDMARK", "6 Kilo", "ስድስት ኪሎ", 9.0447, 38.7614, "Sidist Kilo"],
      ["p-bole-atlas", "STOP", "Bole Atlas", "ቦሌ አትላስ", 8.9976, 38.7836, null],
      ["p-cmc-roundabout", "STOP", "CMC Roundabout", "ሲኤምሲ አደባባይ", 9.0204, 38.8401, null],
      ["p-gerji", "STOP", "Gerji Mebrat Hail", "ገርጂ መብራት ኃይል", 8.9988, 38.8117, "Gerji"],
      ["p-kazanchis", "DESTINATION", "Kazanchis", "ካዛንቺስ", 9.0182, 38.7697, null],
      ["p-kality", "DESTINATION", "Kality", "ቃሊቲ", 8.9028, 38.7618, "Qaliti"],
      ["p-lebu", "STOP", "Lebu", "ለቡ", 8.9586, 38.7179, null],
      ["p-mexico", "DESTINATION", "Mexico Square", "ሜክሲኮ አደባባይ", 9.0108, 38.7457, "Meksiko"],
      ["p-saris", "STOP", "Saris", "ሳሪስ", 8.9561, 38.7623, null],
      ["p-sarbet", "STOP", "Sarbet", "ሳርቤት", 8.9967, 38.7388, null],
      ["p-shiro-meda", "DESTINATION", "Shiro Meda", "ሽሮ ሜዳ", 9.0593, 38.7586, "Shiromeda"],
      ["p-summit", "STOP", "Summit Square", "ሰሚት አደባባይ", 9.0049, 38.8558, null],
      ["p-yeka-abado", "HUB", "Yeka Abado Gate 1", "የካ አባዶ በር 1", 9.0607, 38.8762, null],
    ] as const).map(([id, type, en, am, lat, lng, latin]) =>
      place(id, type, undefined, en, am, { lat, lng }, {
        aliases: latin ? [{ alias: latin, lang: "am-Latn" }] : [],
        ...(id === "p-summit" ? { status: "SUSPENDED" as const } : {}),
        ...(id === "p-yeka-abado" ? { communityId: "c-ayat", pickupAllowed: false, complianceCheckedAt: undefined } : {}),
      }),
    ),
  ];
  const state: MockState = {
    communities,
    places,
    routes: [],
    mfa: new Map(),
    sessions: new Map(),
    versions: new Map(),
  };
  const r12 = [
    { placeId: "p-ayat-gate2", pickupAllowed: true, dropoffAllowed: false },
    { placeId: "p-ayat-square", pickupAllowed: true, dropoffAllowed: true },
    { placeId: "p-cmc-michael", pickupAllowed: true, dropoffAllowed: true },
    { placeId: "p-megenagna", pickupAllowed: true, dropoffAllowed: true },
    { placeId: "p-meskel", pickupAllowed: false, dropoffAllowed: true },
  ];
  const weekdays: ServiceWindow[] = [1, 2, 3, 4, 5].flatMap((weekday) => [
    { weekday, start: "06:00", end: "09:30" },
    { weekday, start: "16:30", end: "20:00" },
  ]);
  state.routes.push(
    withVersion(state, {
      id: "r-12",
      code: "R-12",
      nameEn: "Ayat → Meskel Sq.",
      nameAm: "አያት → መስቀል አደባባይ",
      originCommunityId: "c-ayat",
      directionType: "OUTBOUND",
      reverseRouteId: "r-12r",
      status: "ACTIVE",
      serviceWindows: [...weekdays, { weekday: 6, start: "07:00", end: "12:00" }],
    }, r12, 3, "OSRM"),
    withVersion(state, {
      id: "r-12r",
      code: "R-12R",
      nameEn: "Meskel Sq. → Ayat",
      nameAm: "መስቀል አደባባይ → አያት",
      originCommunityId: "c-ayat",
      directionType: "RETURN",
      reverseRouteId: "r-12",
      status: "ACTIVE",
      serviceWindows: weekdays.filter((w) => w.start === "16:30"),
    }, [
      { placeId: "p-meskel", pickupAllowed: true, dropoffAllowed: false },
      { placeId: "p-megenagna", pickupAllowed: true, dropoffAllowed: true },
      { placeId: "p-cmc-michael", pickupAllowed: true, dropoffAllowed: true },
      { placeId: "p-ayat-gate2", pickupAllowed: false, dropoffAllowed: true },
    ], 1, "OSRM"),
    {
      id: "r-07",
      code: "R-07",
      nameEn: "Ayat → Megenagna",
      nameAm: "አያት → መገናኛ",
      originCommunityId: "c-ayat",
      directionType: "OUTBOUND",
      status: "DRAFT",
      locations: [],
      serviceWindows: [],
    },
    withVersion(state, {
      id: "r-15",
      code: "R-15",
      nameEn: "CMC → Bole",
      nameAm: "ሲኤምሲ → ቦሌ",
      originCommunityId: "c-cmc",
      directionType: "OUTBOUND",
      status: "PAUSED",
      serviceWindows: [{ weekday: 1, start: "06:30", end: "09:00" }],
    }, [
      { placeId: "p-cmc-gate", pickupAllowed: true, dropoffAllowed: false },
      { placeId: "p-cmc-michael", pickupAllowed: true, dropoffAllowed: true },
      { placeId: "p-bole", pickupAllowed: false, dropoffAllowed: true },
    ], 1, "STRAIGHT_LINE"),
    // Twelve stops, for the wide fare matrix.
    withVersion(state, {
      id: "r-21",
      code: "R-21",
      nameEn: "Lebu → Shiro Meda",
      nameAm: "ለቡ → ሽሮ ሜዳ",
      directionType: "OTHER",
      status: "DRAFT",
      serviceWindows: [],
    }, ["p-lebu", "p-sarbet", "p-mexico", "p-meskel", "p-kazanchis", "p-megenagna", "p-cmc-roundabout", "p-gerji", "p-bole-atlas", "p-4kilo", "p-6kilo", "p-shiro-meda"].map((placeId, i, all) => ({
      placeId,
      pickupAllowed: i < all.length - 1,
      dropoffAllowed: i > 0,
    })), 1, "OSRM"),
  );
  return state;
}

const g = globalThis as unknown as { __condoAdminMock?: MockState };
const db = () => (g.__condoAdminMock ??= seed());

// ---------- helpers ----------

const ROUTE_CODE = /^[A-Z0-9][A-Z0-9-]{1,19}$/;

function summary(r: StoredRoute): RouteSummary {
  return {
    id: r.id,
    code: r.code,
    nameEn: r.nameEn,
    nameAm: r.nameAm,
    originCommunityId: r.originCommunityId,
    directionType: r.directionType,
    reverseRouteId: r.reverseRouteId,
    status: r.status,
    stopCount: r.locations.length,
    currentVersion: r.currentVersion,
  };
}
const detail = (r: StoredRoute): RouteDetail => ({ ...summary(r), geometry: r.geometry, locations: r.locations, serviceWindows: r.serviceWindows });

/** 22 km/h average in Addis traffic plus 45 s at each intermediate stop. */
function compute(state: MockState, inputs: RouteLocationInput[], source: RoutePreview["routingSource"]): RoutePreview {
  const pts = inputs.map((l) => state.places.find((p) => p.id === l.placeId)!.location);
  const factor = source === "OSRM" ? 1.25 : 1;
  let offsetM = 0;
  let offsetS = 0;
  const locations = inputs.map((l, i) => {
    if (i > 0) {
      const leg = haversineM(pts[i - 1], pts[i]) * factor;
      offsetM += leg;
      offsetS += leg / (22_000 / 3600) + (i > 1 ? 45 : 0);
    }
    return { seq: i + 1, placeId: l.placeId, offsetM: Math.round(offsetM), typicalOffsetS: Math.round(offsetS) };
  });
  const coordinates: [number, number][] = [];
  pts.forEach((p, i) => {
    if (i > 0 && source === "OSRM") {
      // A gentle bend between stops so the "road" line differs from the straight fallback.
      const prev = pts[i - 1];
      coordinates.push([(prev.lng + p.lng) / 2 + 0.0012, (prev.lat + p.lat) / 2 - 0.0016]);
    }
    coordinates.push([p.lng, p.lat]);
  });
  const geometry: LineString = { type: "LineString", coordinates };
  return { geometry, distanceM: Math.round(offsetM), typicalDurationS: Math.round(offsetS), routingSource: source, locations };
}

function withVersion(
  state: MockState,
  base: Omit<StoredRoute, "currentVersion" | "geometry" | "locations">,
  inputs: RouteLocationInput[],
  version: number,
  source: RoutePreview["routingSource"],
): StoredRoute {
  const p = compute(state, inputs, source);
  const locations: RouteLocation[] = inputs.map((l, i) => {
    const pl = state.places.find((x) => x.id === l.placeId)!;
    return {
      seq: i + 1,
      placeId: l.placeId,
      place: { nameEn: pl.nameEn, nameAm: pl.nameAm, type: pl.type, location: pl.location },
      offsetM: p.locations[i].offsetM,
      typicalOffsetS: p.locations[i].typicalOffsetS,
      pickupAllowed: l.pickupAllowed,
      dropoffAllowed: l.dropoffAllowed,
    };
  });
  return {
    ...base,
    geometry: p.geometry,
    locations,
    currentVersion: {
      id: `${base.id}-v${version}`,
      version,
      distanceM: p.distanceM,
      typicalDurationS: p.typicalDurationS,
      effectiveFrom: new Date().toISOString(),
      routingSource: source,
    },
  };
}

function versionList(state: MockState, r: StoredRoute): RouteVersion[] {
  const old = state.versions.get(r.id) ?? [];
  const cur = r.currentVersion
    ? [{ ...r.currentVersion, createdAt: r.currentVersion.effectiveFrom, stopCount: r.locations.length, current: true }]
    : [];
  return [...cur, ...old];
}

/** RouteService.validateLocations: preview checks only 2+ known, distinct places; `full` adds the save rules. */
function validateLocations(state: MockState, raw: unknown, full: boolean): FieldError[] | RouteLocationInput[] {
  const list = (raw as { locations?: unknown })?.locations;
  if (!Array.isArray(list) || list.length < 2) return [{ field: "locations", message: "at least 2 locations are required" }];
  const errors: FieldError[] = [];
  const inputs = list as RouteLocationInput[];
  const seen = new Set<string>();
  inputs.forEach((l, i) => {
    const field = `locations[${i}]`;
    const pl = state.places.find((p) => p.id === l.placeId);
    if (!pl) return void errors.push({ field: `${field}.placeId`, message: "unknown place" });
    if (seen.has(pl.id)) return void errors.push({ field: `${field}.placeId`, message: "repeated place" });
    seen.add(pl.id);
    if (!full) return;
    if (pl.status !== "ACTIVE") errors.push({ field: `${field}.placeId`, message: "the place is not active" });
    if (!l.pickupAllowed && !l.dropoffAllowed) errors.push({ field, message: "allow pickup, drop-off or both" });
    if (l.pickupAllowed && (!pl.pickupAllowed || !pl.complianceCheckedAt))
      errors.push({ field: `${field}.pickupAllowed`, message: "the place does not allow pickup" });
    if (l.dropoffAllowed && !pl.dropoffAllowed) errors.push({ field: `${field}.dropoffAllowed`, message: "the place does not allow drop-off" });
  });
  if (full) {
    if (!inputs[0].pickupAllowed) errors.push({ field: "locations[0].pickupAllowed", message: "the first location must allow pickup" });
    const last = inputs.length - 1;
    if (!inputs[last].dropoffAllowed)
      errors.push({ field: `locations[${last}].dropoffAllowed`, message: "the last location must allow drop-off" });
    const from = (raw as { effectiveFrom?: string }).effectiveFrom;
    if (from && Date.parse(from) < Date.now() - 60_000) errors.push({ field: "effectiveFrom", message: "must not be in the past" });
  }
  return errors.length ? errors : inputs;
}

const HHMM = /^([01]\d|2[0-3]):[0-5]\d$/;
const TEXT = /^(?=.*\S)[^\p{Cc}<>]{1,120}$/u;
const PLACE_TYPES = ["HUB", "LANDMARK", "DESTINATION", "STOP"];
const PLACE_STATUSES = ["DRAFT", "ACTIVE", "SUSPENDED", "RETIRED"];

/** Bean-validation of NewPlace / PlacePatch, plus the community check. */
function placeErrors(state: MockState, req: Partial<Place>, create: boolean): FieldError[] {
  const errors: FieldError[] = [];
  const need = (key: keyof Place) => create || req[key] != null;
  if (need("type") && !PLACE_TYPES.includes(String(req.type))) errors.push({ field: "type", message: "must not be null" });
  if (req.status != null && !PLACE_STATUSES.includes(req.status)) errors.push({ field: "status", message: "unknown status" });
  for (const key of ["nameEn", "nameAm"] as const) if (need(key) && !TEXT.test(String(req[key] ?? ""))) errors.push({ field: key, message: "must be 1–120 characters without < or >" });
  for (const key of ["subcity", "woreda"] as const) {
    const v = req[key];
    if (v != null && v !== "" && !TEXT.test(v)) errors.push({ field: key, message: "must be 1–120 characters without < or >" });
  }
  for (const key of ["instructionsEn", "instructionsAm"] as const) {
    const v = req[key];
    if (v != null && !/^[^<>]{0,500}$/.test(v)) errors.push({ field: key, message: "at most 500 characters, without < or >" });
  }
  if (need("location")) {
    const l = req.location;
    if (!l || !(Math.abs(l.lat) <= 90)) errors.push({ field: "location.lat", message: "must be between -90 and 90" });
    else if (!(Math.abs(l.lng) <= 180)) errors.push({ field: "location.lng", message: "must be between -180 and 180" });
  }
  if (req.communityId && !state.communities.some((c) => c.id === req.communityId)) errors.push({ field: "communityId", message: "unknown community" });
  return errors;
}

function aliasErrors(list: Place["aliases"], field: string): FieldError[] {
  const errors: FieldError[] = [];
  const seen = new Set<string>();
  list.forEach((a, i) => {
    const text = String(a?.alias ?? "").trim();
    if (!TEXT.test(text)) errors.push({ field: `${field}[${i}].alias`, message: "must be 1–120 characters without < or >" });
    else if (seen.has(text)) errors.push({ field: `${field}[${i}].alias`, message: "repeated alias" });
    if (!["en", "am", "am-Latn"].includes(String(a?.lang))) errors.push({ field: `${field}[${i}].lang`, message: "must be en, am or am-Latn" });
    seen.add(text);
  });
  return errors;
}

// ---------- dispatcher ----------

export async function handleMock(method: string, path: string, body: unknown, token: string | null, idempotencyKey?: string): Promise<RawResponse> {
  await new Promise((r) => setTimeout(r, 120));
  const state = db();
  const url = new URL(path, "http://mock.local");
  const p = url.pathname.replace(/^\/admin\/v1/, "");
  const q = url.searchParams;
  const b = (body ?? {}) as Record<string, unknown>;

  // --- staff auth (anonymous), as StaffSignIn ---
  if (method === "POST" && p === "/auth/login") {
    const email = String(b.email ?? "").trim().toLowerCase();
    if (email === "rate@condoride.et") return problem(429, "RATE_LIMITED", { retryAfterSeconds: 270 });
    const account = findAccount(email);
    if (!account || account.password !== b.password) return problem(401, "INVALID_CREDENTIALS");
    if (account.status === "DISABLED") return problem(403, "ACCOUNT_DISABLED");
    const mfaToken = randomUUID().replace(/-/g, "") + randomUUID().replace(/-/g, "").slice(0, 11);
    const expiresAt = Date.now() + 5 * 60_000;
    state.mfa.set(mfaToken, { email, attempts: 0, expiresAt, pendingSecret: false, dead: false });
    return ok({ mfaToken, mfaTokenExpiresAt: new Date(expiresAt).toISOString(), mfaEnrolled: account.mfaEnrolled });
  }
  if (method === "POST" && p.startsWith("/auth/mfa/")) {
    const step = state.mfa.get(String(b.mfaToken ?? ""));
    // Unknown, used, expired or exhausted tokens.
    if (!step || step.dead || step.expiresAt < Date.now()) return problem(401, "UNAUTHENTICATED", { detail: "This sign-in attempt has expired." });
    const account = findAccount(step.email);
    if (!account) return problem(401, "UNAUTHENTICATED", { detail: "This sign-in attempt has expired." });
    const enrolled = account.mfaEnrolled;
    if (p === "/auth/mfa/enrol") {
      if (enrolled) return problem(409, "INVALID_STATE", { detail: "An authenticator app is already set up for this account." });
      step.pendingSecret = true;
      const secret = "JBSWY3DPEHPK3PXPK4ZQ";
      const label = encodeURIComponent(`Condo Ride:${step.email}`);
      return ok({ secret, otpauthUri: `otpauth://totp/${label}?secret=${secret}&issuer=Condo%20Ride&digits=6&period=30` });
    }
    if (p === "/auth/mfa/enrol/confirm" || p === "/auth/mfa/verify") {
      if (!/^\d{6}$/.test(String(b.code ?? ""))) return invalid([{ field: "code", message: "must match \"^[0-9]{6}$\"" }]);
      if (p === "/auth/mfa/enrol/confirm") {
        if (enrolled) return problem(409, "INVALID_STATE", { detail: "An authenticator app is already set up for this account." });
        if (!step.pendingSecret) return problem(409, "INVALID_STATE", { detail: "Start the authenticator setup first." });
      } else if (!enrolled) {
        return problem(401, "MFA_REQUIRED", { detail: "Set up your authenticator app first." });
      }
      if (b.code !== CODE) {
        step.attempts += 1;
        const remaining = Math.max(0, MFA_ATTEMPTS - step.attempts);
        if (remaining === 0) step.dead = true;
        return problem(401, "MFA_INVALID", { attemptsRemaining: remaining });
      }
      step.dead = true;
      account.mfaEnrolled = true;
      account.lastSignedInAt = new Date().toISOString();
      const staff: Staff = profileOf(account);
      const accessToken = "mock_" + randomUUID();
      state.sessions.set(accessToken, account.id);
      return ok({ accessToken, accessTokenExpiresAt: new Date(Date.now() + 8 * 3600_000).toISOString(), staff } satisfies StaffSession);
    }
  }

  // --- everything below needs a staff session ---
  const staffId = token ? state.sessions.get(token) : undefined;
  const me = staffId ? accountById(staffId) : undefined;
  if (!me || me.status === "DISABLED") return problem(401, "UNAUTHENTICATED");

  if (method === "POST" && p === "/auth/logout") {
    state.sessions.delete(token!);
    return empty();
  }
  if (method === "GET" && p === "/me") return ok(profileOf(me));
  // A temporary password must be changed before anything else.
  if (me.mustChangePassword && p !== "/me/password")
    return problem(403, "FORBIDDEN", { detail: "Change your temporary password before using the console." });

  const m2 = handleM2({ method, p, q, b, body, me, token: token!, sessions: state.sessions, communityIds: state.communities.map((c) => c.id) });
  if (m2) return m2;
  const pricing = handleM3a({ method, p, q, b, me, routes: state.routes });
  if (pricing) return pricing;
  const rides = handleM3c({ method, p, q, me, routes: state.routes });
  if (rides) return rides;
  const payments = handleM4({ method, p, q, b, me, idempotencyKey });
  if (payments) return payments;
  const demand = handleM5({ method, p, q, b, me, routes: state.routes });
  if (demand) return demand;
  const safety = handleM7({ method, p, q, b, me, routes: state.routes });
  if (safety) return safety;
  const support = handleM7b({ method, p, q, b, me, routes: state.routes });
  if (support) return support;
  const rewards = handleM7c({ method, p, q, b, me, routes: state.routes }, idempotencyKey);
  if (rewards) return rewards;
  const reports = handleM7d({ method, p, q, b, me, routes: state.routes });
  if (reports) return reports;
  const settings = handleM7f({ method, p, q, b, me });
  if (settings) return settings;
  // Finance roles read routes and nothing else here. (The API refuses every role but Platform admin and Operations
  // manager; the mock is looser for the other roles.)
  const mine = me.roles.map((r) => r.role);
  if (mine.length && mine.every((r) => r === "FINANCE_OFFICER" || r === "FINANCE_APPROVER") && !(method === "GET" && /^\/routes(\/[^/]+(\/versions)?)?$/.test(p)))
    return problem(403, "FORBIDDEN");
  if (method === "GET" && p === "/communities") return ok(state.communities);

  if (method === "GET" && p === "/places") {
    // PlaceService.page: names and aliases (en, am, am-Latn) contain the query; ordered by English name, then id.
    const query = (q.get("query") ?? "").trim().replace(/\s+/g, " ").toLowerCase();
    const limit = Math.min(Math.max(Number(q.get("limit") ?? 20) || 20, 1), 100);
    const items = state.places
      .filter(
        (pl) =>
          (!query ||
            pl.nameEn.toLowerCase().includes(query) ||
            pl.nameAm.includes(query) ||
            pl.aliases.some((a) => a.alias.toLowerCase().includes(query))) &&
          (!q.get("type") || pl.type === q.get("type")) &&
          (!q.get("communityId") || pl.communityId === q.get("communityId")) &&
          (!q.get("status") || pl.status === q.get("status")),
      )
      .sort((a, z) => a.nameEn.localeCompare(z.nameEn) || a.id.localeCompare(z.id));
    const cursor = q.get("cursor");
    let start = 0;
    if (cursor) {
      const [name, id] = Buffer.from(cursor, "base64url").toString("utf8").split("\u0000");
      if (!id) return problem(400, "VALIDATION_FAILED", { detail: "The cursor is not valid." });
      start = items.findIndex((x) => x.nameEn.localeCompare(name) > 0 || (x.nameEn === name && x.id > id));
      if (start < 0) start = items.length;
    }
    const page = items.slice(start, start + limit);
    const more = start + limit < items.length;
    const last = page[page.length - 1];
    return ok({ items: page, nextCursor: more && last ? Buffer.from(`${last.nameEn}\u0000${last.id}`, "utf8").toString("base64url") : undefined });
  }
  if (method === "POST" && p === "/places") {
    const req = b as Partial<Place> & { aliases?: Place["aliases"] };
    const errors = placeErrors(state, req, true);
    if (req.pickupAllowed) errors.push({ field: "pickupAllowed", message: "run the stop compliance check before allowing pickup" });
    else if (req.dropoffAllowed === false) errors.push({ field: "dropoffAllowed", message: "a place must allow pickup or drop-off" });
    errors.push(...aliasErrors(req.aliases ?? [], "aliases"));
    if (errors.length) return invalid(errors);
    const created = place("p-" + randomUUID().slice(0, 8), req.type!, req.communityId ?? undefined, req.nameEn!.trim(), req.nameAm!.trim(), req.location!, {
      instructionsEn: req.instructionsEn?.trim() || undefined,
      instructionsAm: req.instructionsAm?.trim() || undefined,
      subcity: req.subcity?.trim() || undefined,
      woreda: req.woreda?.trim() || undefined,
      pickupAllowed: false,
      dropoffAllowed: true,
      complianceCheckedAt: undefined,
      status: req.status ?? "ACTIVE",
      aliases: (req.aliases ?? []).map((a) => ({ alias: a.alias.trim(), lang: a.lang })),
    });
    state.places.push(created);
    return ok(created, 201);
  }
  const pm = p.match(/^\/places\/([^/]+)(\/aliases|\/compliance-check)?$/);
  if (pm) {
    const pl = state.places.find((x) => x.id === decodeURIComponent(pm[1]));
    if (!pl) return problem(404, "NOT_FOUND");
    const sub = pm[2];
    if (!sub && method === "GET") return ok(pl);
    if (!sub && method === "PATCH") {
      const req = b as Partial<Place>;
      const errors = placeErrors(state, req, false);
      if (errors.length) return invalid(errors);
      const next: Place = { ...pl };
      for (const key of ["type", "status", "location"] as const) if (req[key] != null) Object.assign(next, { [key]: req[key] });
      // An empty string clears the community (the place becomes city-wide).
      if (req.communityId === "") next.communityId = undefined;
      else if (req.communityId) next.communityId = req.communityId;
      for (const key of ["nameEn", "nameAm", "instructionsEn", "instructionsAm", "subcity", "woreda"] as const) {
        const v = req[key];
        if (v != null) Object.assign(next, { [key]: v.trim() || undefined });
      }
      if (typeof req.pickupAllowed === "boolean") next.pickupAllowed = req.pickupAllowed;
      if (typeof req.dropoffAllowed === "boolean") next.dropoffAllowed = req.dropoffAllowed;
      if (next.pickupAllowed && !next.complianceCheckedAt)
        return invalid([{ field: "pickupAllowed", message: "run the stop compliance check before allowing pickup" }]);
      if (!next.pickupAllowed && !next.dropoffAllowed) return invalid([{ field: "dropoffAllowed", message: "a place must allow pickup or drop-off" }]);
      // Upcoming backend rule: an active route version keeps its places active, and its pickup stops keep pickup.
      const users = state.routes.filter((r) => r.status === "ACTIVE" && r.locations.some((l) => l.placeId === pl.id));
      const codes = (users.length > 1 ? "routes " : "route ") + users.map((r) => r.code).join(" and ");
      if (users.length && (next.status === "SUSPENDED" || next.status === "RETIRED") && pl.status === "ACTIVE")
        return problem(409, "INVALID_STATE", { detail: `The active version of ${codes} uses this place. Save a route version without it first.` });
      if (pl.pickupAllowed && !next.pickupAllowed && users.some((r) => r.locations.some((l) => l.placeId === pl.id && l.pickupAllowed)))
        return problem(409, "INVALID_STATE", { detail: `The active version of ${codes} picks up passengers here. Save a route version without pickup at this stop first.` });
      if (pl.dropoffAllowed && !next.dropoffAllowed && users.some((r) => r.locations.some((l) => l.placeId === pl.id && l.dropoffAllowed)))
        return problem(409, "INVALID_STATE", { detail: `The active version of ${codes} drops passengers here. Save a route version without drop-off at this stop first.` });
      Object.assign(pl, next);
      // Route stops show the place's current name and position.
      for (const r of state.routes) for (const l of r.locations) if (l.placeId === pl.id) l.place = { nameEn: pl.nameEn, nameAm: pl.nameAm, type: pl.type, location: pl.location };
      return ok(pl);
    }
    if (sub === "/aliases" && method === "PUT") {
      if (!Array.isArray(body)) return invalid([{ field: "aliases", message: "expected a list" }]);
      const list = body as Place["aliases"];
      const errors = aliasErrors(list, "");
      if (errors.length) return invalid(errors);
      pl.aliases = list.map((a) => ({ alias: a.alias.trim(), lang: a.lang }));
      return ok(pl);
    }
    if (sub === "/compliance-check" && method === "POST") {
      const note = (b as { note?: string }).note;
      if (note != null && note.length > 500) return invalid([{ field: "note", message: "at most 500 characters" }]);
      pl.complianceCheckedAt = new Date().toISOString();
      return ok(pl);
    }
  }

  if (method === "GET" && p === "/routes") {
    const list = state.routes.filter(
      (r) => (!q.get("communityId") || r.originCommunityId === q.get("communityId")) && (!q.get("status") || r.status === q.get("status")),
    );
    return ok(list.map(summary));
  }
  if (method === "POST" && p === "/routes/preview") {
    const v = validateLocations(state, b, false);
    if (v.length && "field" in v[0]) return invalid(v as FieldError[]);
    return ok(compute(state, v as RouteLocationInput[], "STRAIGHT_LINE"));
  }
  if (method === "POST" && p === "/routes") {
    const req = b as Partial<CreateRouteRequest>;
    const errors: FieldError[] = [];
    const code = String(req.code ?? "");
    if (!ROUTE_CODE.test(code)) errors.push({ field: "code", message: 'must match "^[A-Z0-9][A-Z0-9-]{1,19}$"' });
    if (!String(req.nameEn ?? "").trim()) errors.push({ field: "nameEn", message: "Required." });
    if (!String(req.nameAm ?? "").trim()) errors.push({ field: "nameAm", message: "Required." });
    if (req.originCommunityId && !state.communities.some((c) => c.id === req.originCommunityId))
      errors.push({ field: "originCommunityId", message: "unknown community" });
    if (!["OUTBOUND", "RETURN", "OTHER"].includes(String(req.directionType))) errors.push({ field: "directionType", message: "Choose a direction." });
    if (errors.length) return invalid(errors);
    if (state.routes.some((r) => r.code === code))
      return problem(409, "INVALID_STATE", { detail: "Another route already uses this code.", errors: [{ field: "code", message: "Another route already uses this code." }] });
    const route: StoredRoute = {
      id: "r-" + randomUUID().slice(0, 8),
      code,
      nameEn: String(req.nameEn).trim(),
      nameAm: String(req.nameAm).trim(),
      originCommunityId: req.originCommunityId ?? undefined,
      directionType: req.directionType!,
      status: "DRAFT",
      locations: [],
      serviceWindows: [],
    };
    state.routes.push(route);
    return ok(summary(route), 201);
  }

  const m = p.match(/^\/routes\/([^/]+)(\/versions|\/reverse|\/service-windows)?$/);
  if (m) {
    const route = state.routes.find((r) => r.id === decodeURIComponent(m[1]));
    if (!route) return problem(404, "NOT_FOUND");
    const sub = m[2];
    if (!sub && method === "GET") return ok(detail(route));
    if (sub === "/versions" && method === "GET") return ok(versionList(state, route));
    if (!sub && method === "PATCH") {
      const req = b as PatchRouteRequest;
      if (req.status && req.status !== route.status) {
        const allowed: Record<RouteStatus, RouteStatus[]> = {
          DRAFT: ["ACTIVE", "RETIRED"],
          ACTIVE: ["PAUSED", "RETIRED"],
          PAUSED: ["ACTIVE", "RETIRED"],
          RETIRED: [],
        };
        if (!allowed[route.status].includes(req.status)) return problem(409, "INVALID_STATE");
        if (req.status === "ACTIVE" && !route.currentVersion) return problem(409, "INVALID_STATE");
        route.status = req.status;
      }
      if (req.nameEn != null) {
        if (!req.nameEn.trim()) return invalid([{ field: "nameEn", message: "Required." }]);
        route.nameEn = req.nameEn.trim();
      }
      if (req.nameAm != null) {
        if (!req.nameAm.trim()) return invalid([{ field: "nameAm", message: "Required." }]);
        route.nameAm = req.nameAm.trim();
      }
      if (req.directionType) route.directionType = req.directionType;
      return ok(summary(route));
    }
    if (sub === "/versions" && method === "POST") {
      if (route.status === "RETIRED") return problem(409, "INVALID_STATE");
      const v = validateLocations(state, b, true);
      if (v.length && "field" in v[0]) return invalid(v as FieldError[]);
      if (route.currentVersion) {
        const prev = versionList(state, route)[0];
        state.versions.set(route.id, [{ ...prev, current: false }, ...(state.versions.get(route.id) ?? [])]);
      }
      const next = withVersion(state, route, v as RouteLocationInput[], (route.currentVersion?.version ?? 0) + 1, "OSRM");
      Object.assign(route, { geometry: next.geometry, locations: next.locations, currentVersion: next.currentVersion });
      return ok(detail(route), 201);
    }
    if (sub === "/reverse" && method === "PUT") {
      const target = b.reverseRouteId == null ? null : String(b.reverseRouteId);
      if (target === route.id) return invalid([{ field: "reverseRouteId", message: "A route cannot be its own return." }]);
      const other = target ? state.routes.find((r) => r.id === target) : null;
      if (target && !other) return invalid([{ field: "reverseRouteId", message: "Unknown route." }]);
      // Links are kept symmetric: unlink the old partners, then link both ways.
      for (const r of state.routes) if (r.reverseRouteId === route.id || (other && r.reverseRouteId === other.id)) delete r.reverseRouteId;
      route.reverseRouteId = other?.id;
      if (other) other.reverseRouteId = route.id;
      return ok(summary(route));
    }
    if (sub === "/service-windows" && method === "PUT") {
      if (!Array.isArray(body)) return invalid([{ field: "serviceWindows", message: "Expected a list." }]);
      const list = body as ServiceWindow[];
      const errors: FieldError[] = [];
      list.forEach((w, i) => {
        if (!(w.weekday >= 1 && w.weekday <= 7)) errors.push({ field: `[${i}].weekday`, message: "Weekday must be 1–7." });
        if (!HHMM.test(w.start) || !HHMM.test(w.end) || w.start >= w.end)
          errors.push({ field: `[${i}].end`, message: "End must be after start." });
      });
      if (errors.length) return invalid(errors);
      route.serviceWindows = [...list].sort((a, z) => a.weekday - z.weekday || a.start.localeCompare(z.start));
      return ok(route.serviceWindows);
    }
  }

  return problem(404, "NOT_FOUND");
}
