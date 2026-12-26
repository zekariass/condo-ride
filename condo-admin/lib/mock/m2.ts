import "server-only";

/**
 * M2 part of the dev mock (see server.ts): staff directory and management, drivers, documents and vehicles,
 * following the M2 contract and its clarifications:
 *
 * - Roles: decisions need VERIFICATION_OFFICER; reading, suspending and reinstating need VERIFICATION_OFFICER or
 *   OPERATIONS_MANAGER; PLATFORM_ADMIN alone gets 403 there. Staff management is PLATFORM_ADMIN only.
 * - Driver transitions: start-review only from SUBMITTED; approve, reject, request-changes only from UNDER_REVIEW;
 *   suspend from APPROVED; reinstate from SUSPENDED. Documents can be decided while the driver is UNDER_REVIEW,
 *   APPROVED or SUSPENDED (renewals: an approved document stays in force until its renewal is approved).
 * - Vehicles: approve with passenger seats only while PENDING and every required document is approved.
 * - Staff: nobody changes their own roles, disables themselves or resets their own credentials; the last active
 *   PLATFORM_ADMIN stays; role changes, disabling and resets revoke that person's sessions. A temporary password
 *   must be changed (`mustChangePassword`), and until then other calls get 403.
 *
 * Accounts (password dev-password unless noted, code 123456): admin@condoride.et (Platform admin),
 * officer@condoride.et (Verification officer), ops@condoride.et (Operations manager), new@condoride.et (Platform
 * admin, enrols first), temp@condoride.et with password temporary-pass-1 (must change it), disabled@condoride.et.
 */
import { randomBytes, randomUUID } from "node:crypto";

import type { RawResponse } from "../api";
import type { FieldError, StaffRole } from "../api-types";
import type {
  AdminDocument,
  AdminVehicle,
  ChecklistItem,
  DocumentType,
  DriverDetail,
  DriverHistoryEntry,
  DriverListItem,
  DriverStatus,
  OperatorType,
  StaffMember,
  StaffProfile,
  VehicleDocumentType,
  VehicleStatus,
} from "../api-types-m2";
import { DRIVER_STATUSES, EXPIRY_REQUIRED } from "../api-types-m2";
import { DOCUMENT_TYPE_LABEL } from "../strings";
import { empty, invalid, ok, problem } from "./util";

// ---------- staff directory ----------

export type Account = StaffMember & { password: string; mustChangePassword: boolean };

const PASSWORD = "dev-password";
const G = (role: StaffRole["role"]): StaffRole => ({ role, scopeType: "GLOBAL" });

function seedAccounts(): Account[] {
  const a = (id: string, email: string, fullName: string, roles: StaffRole[], extra: Partial<Account> = {}): Account => ({
    id,
    email,
    fullName,
    status: "ACTIVE",
    mfaEnrolled: true,
    roles,
    password: PASSWORD,
    mustChangePassword: false,
    lastSignedInAt: "2026-12-24T06:12:00Z",
    ...extra,
  });
  return [
    a("5a000000-0000-4000-8000-000000000001", "admin@condoride.et", "Selam Tesfaye", [G("PLATFORM_ADMIN")]),
    a("5a000000-0000-4000-8000-000000000002", "officer@condoride.et", "Hanna Bekele", [G("VERIFICATION_OFFICER")]),
    a("5a000000-0000-4000-8000-000000000003", "ops@condoride.et", "Dawit Alemu", [G("OPERATIONS_MANAGER"), { role: "SUPPORT_AGENT", scopeType: "COMMUNITY", scopeId: "c-ayat" }]),
    a("5a000000-0000-4000-8000-000000000004", "new@condoride.et", "New Staff Member", [G("PLATFORM_ADMIN")], { mfaEnrolled: false, lastSignedInAt: undefined }),
    a("5a000000-0000-4000-8000-000000000005", "temp@condoride.et", "Meron Haile", [G("VERIFICATION_OFFICER")], {
      password: "temporary-pass-1",
      mustChangePassword: true,
      lastSignedInAt: undefined,
    }),
    a("5a000000-0000-4000-8000-000000000006", "disabled@condoride.et", "Former Officer", [G("VERIFICATION_OFFICER")], { status: "DISABLED" }),
    a("5a000000-0000-4000-8000-000000000007", "admin@condoride.local", "Local Admin", [G("PLATFORM_ADMIN")], {
      password: "condo-ride-local-admin",
      mfaEnrolled: false,
      lastSignedInAt: undefined,
    }),
    // M7a safety desk (lib/mock/m7.ts).
    a("5a000000-0000-4000-8000-000000000014", "safety@condoride.et", "Sara Tilahun", [G("SAFETY_OFFICER")]),
    // M7b support desk (lib/mock/m7b.ts).
    a("5a000000-0000-4000-8000-000000000015", "support@condoride.et", "Bethlehem Worku", [G("SUPPORT_AGENT")]),
    // M7d reports (lib/mock/m7d.ts).
    a("5a000000-0000-4000-8000-000000000016", "analyst@condoride.et", "Yonas Girma", [G("ANALYST")]),
    // M3a pricing (lib/mock/m3a.ts).
    a("5a000000-0000-4000-8000-000000000011", "finance@condoride.et", "Liya Mengistu", [G("FINANCE_OFFICER")]),
    a("5a000000-0000-4000-8000-000000000012", "approver@condoride.et", "Tewodros Kassa", [G("FINANCE_APPROVER")]),
    a("5a000000-0000-4000-8000-000000000013", "pricing@condoride.et", "Rahel Desta", [G("OPERATIONS_MANAGER"), G("FINANCE_OFFICER"), G("FINANCE_APPROVER")]),
  ];
}

export const profileOf = (a: Account): StaffProfile => ({ id: a.id, email: a.email, fullName: a.fullName, roles: a.roles, mustChangePassword: a.mustChangePassword });
const memberOf = (a: Account): StaffMember => ({
  id: a.id,
  email: a.email,
  fullName: a.fullName,
  status: a.status,
  mfaEnrolled: a.mfaEnrolled,
  lastSignedInAt: a.lastSignedInAt,
  roles: a.roles,
});

// ---------- drivers, documents, vehicles ----------

type MDriver = {
  id: string;
  name: string;
  phoneMasked: string;
  operatorType: OperatorType;
  status: DriverStatus;
  licenceGrade?: string;
  reviewNote?: string;
  suspensionReason?: string;
  submittedAt?: string;
  approvedAt?: string;
  history: DriverHistoryEntry[];
};

type MDoc = AdminDocument & { type: DocumentType; driverId: string; vehicleId?: string };
type MVehicle = AdminVehicle;

const DRIVER_DOCS: DocumentType[] = ["PHOTO", "NATIONAL_ID", "DRIVING_LICENCE", "OPERATING_LICENCE"];
const VEHICLE_DOCS: VehicleDocumentType[] = ["LIBRE", "BOLO_INSPECTION", "THIRD_PARTY_INSURANCE", "VEHICLE_PHOTO", "OWNER_AUTHORISATION"];
const CATEGORY_MAX: Record<string, number> = { CAR: 4, MINIBUS: 12 };
const PDF_TYPES: DocumentType[] = ["LIBRE", "THIRD_PARTY_INSURANCE"];

type M2State = {
  accounts: Account[];
  drivers: MDriver[];
  docs: MDoc[];
  vehicles: MVehicle[];
  /** Signed view links: signature → document and expiry. */
  links: Map<string, { docId: string; expiresAt: number }>;
};

const uuid = (prefix: string, n: number) => `${prefix}000000-0000-4000-8000-${String(n).padStart(12, "0")}`;

function seedVerification(state: Pick<M2State, "drivers" | "docs" | "vehicles">) {
  let docN = 0;
  const doc = (driverId: string, type: DocumentType, status: AdminDocument["status"], extra: Partial<MDoc> = {}): MDoc => ({
    id: uuid("d0c", ++docN),
    type,
    driverId,
    status,
    contentType: PDF_TYPES.includes(type) ? "application/pdf" : "image/jpeg",
    uploadedAt: "2026-12-19T08:30:00Z",
    documentNumber: type === "NATIONAL_ID" ? "FAN 4821 7730 19" : type === "DRIVING_LICENCE" ? "AA-0451288" : undefined,
    expiresOn: EXPIRY_REQUIRED.includes(type) ? "2028-03-14" : undefined,
    ...(status === "APPROVED" ? { reviewedAt: "2026-12-21T09:05:00Z", reviewedByName: "Hanna Bekele" } : {}),
    ...extra,
  });
  const vehicle = (n: number, ownerId: string, v: Partial<MVehicle>): MVehicle => ({
    id: uuid("7e0", n),
    categoryCode: "CAR",
    plateCode: "3",
    plateRegion: "AA",
    plateNumber: `B${45600 + n}`,
    make: "Toyota",
    model: "Vitz",
    colourEn: "White",
    colourAm: "ነጭ",
    modelYear: 2014,
    relation: "OWNER",
    status: "PENDING",
    drivers: [{ driverId: ownerId, relation: "OWNER", status: "ACTIVE" }],
    createdAt: "2026-12-18T10:00:00Z",
    ...v,
  });
  const vdocs = (driverId: string, vehicleId: string, statuses: Partial<Record<VehicleDocumentType, AdminDocument["status"] | Partial<MDoc>>>) => {
    for (const type of VEHICLE_DOCS) {
      const s = statuses[type];
      if (!s) continue;
      state.docs.push(typeof s === "string" ? doc(driverId, type, s, { vehicleId }) : doc(driverId, type, s.status ?? "PENDING", { vehicleId, ...s }));
    }
  };
  const ddocs = (driverId: string, statuses: Partial<Record<DocumentType, AdminDocument["status"] | Partial<MDoc>>>) => {
    for (const type of DRIVER_DOCS) {
      const s = statuses[type];
      if (!s) continue;
      state.docs.push(typeof s === "string" ? doc(driverId, type, s) : doc(driverId, type, s.status ?? "PENDING", s));
    }
  };
  const allDocs = (s: AdminDocument["status"]) => Object.fromEntries(DRIVER_DOCS.map((t) => [t, s]));
  const allVehicleDocs = (s: AdminDocument["status"]) => ({ LIBRE: s, BOLO_INSPECTION: s, THIRD_PARTY_INSURANCE: s, VEHICLE_PHOTO: s });
  const byDriver = (from: DriverStatus | undefined, to: DriverStatus, at: string): DriverHistoryEntry => ({ from, to, actorType: "USER", at });
  const byStaff = (from: DriverStatus, to: DriverStatus, at: string, name: string, reason?: string): DriverHistoryEntry => ({
    from,
    to,
    actorType: "STAFF",
    actorName: name,
    reason,
    at,
  });

  const d = (n: number, name: string, status: DriverStatus, extra: Partial<MDriver> = {}): MDriver => ({
    id: uuid("d1e", n),
    name,
    phoneMasked: `+251 9•• ••• ${String(1000 + n * 37).slice(-4, -2)} ${String(1000 + n * 37).slice(-2)}`,
    operatorType: "LICENSED_RIDE_HAILING_CAR",
    status,
    licenceGrade: "Automobile (Grade 3)",
    submittedAt: status === "APPLICANT" ? undefined : `2026-12-${String(10 + (n % 12)).padStart(2, "0")}T07:${String(10 + n).slice(-2)}:00Z`,
    history: status === "APPLICANT" ? [] : [byDriver("APPLICANT", "SUBMITTED", `2026-12-${String(10 + (n % 12)).padStart(2, "0")}T07:00:00Z`)],
    ...extra,
  });

  // 1 · submitted, untouched
  const abebe = d(1, "Abebe Kebede", "SUBMITTED", { submittedAt: "2026-12-20T07:15:00Z" });
  ddocs(abebe.id, allDocs("PENDING"));
  const v1 = vehicle(1, abebe.id, {});
  vdocs(abebe.id, v1.id, allVehicleDocs("PENDING"));

  // 2 · under review, approval blocked (A02a)
  const tigist = d(2, "Tigist Alemu", "UNDER_REVIEW", {
    submittedAt: "2026-12-12T06:40:00Z",
    history: [
      byDriver("APPLICANT", "SUBMITTED", "2026-12-12T06:40:00Z"),
      byStaff("SUBMITTED", "UNDER_REVIEW", "2026-12-21T08:50:00Z", "Hanna Bekele"),
    ],
  });
  ddocs(tigist.id, { PHOTO: "APPROVED", NATIONAL_ID: "APPROVED", DRIVING_LICENCE: "PENDING" });
  const v2 = vehicle(2, tigist.id, { model: "Corolla", modelYear: 2016, colourEn: "Silver", colourAm: "ብር" });
  vdocs(tigist.id, v2.id, { LIBRE: "APPROVED", BOLO_INSPECTION: "PENDING", THIRD_PARTY_INSURANCE: "PENDING", VEHICLE_PHOTO: "APPROVED" });

  // 3 · under review, ready to approve; minibus with a document to check again after a vehicle change
  const yonas = d(3, "Yonas Girma", "UNDER_REVIEW", {
    operatorType: "CONTRACT_MINIBUS",
    licenceGrade: "Public transport (Grade 4)",
    submittedAt: "2026-12-11T05:55:00Z",
    history: [byDriver("APPLICANT", "SUBMITTED", "2026-12-11T05:55:00Z"), byStaff("SUBMITTED", "UNDER_REVIEW", "2026-12-22T07:30:00Z", "Hanna Bekele")],
  });
  ddocs(yonas.id, allDocs("APPROVED"));
  const v3 = vehicle(3, yonas.id, { categoryCode: "MINIBUS", make: "Toyota", model: "HiAce", modelYear: 2012, colourEn: "Blue", colourAm: "ሰማያዊ", plateCode: "1" });
  vdocs(yonas.id, v3.id, {
    LIBRE: "APPROVED",
    BOLO_INSPECTION: "APPROVED",
    THIRD_PARTY_INSURANCE: "APPROVED",
    VEHICLE_PHOTO: { status: "PENDING", reviewedAt: "2026-12-22T07:40:00Z", reviewedByName: "Hanna Bekele" },
  });

  // 4 · approved, with a renewal waiting and a second driver linked to the vehicle
  const mekdes = d(4, "Mekdes Tadesse", "APPROVED", {
    approvedAt: "2026-11-02T09:00:00Z",
    submittedAt: "2026-10-28T09:00:00Z",
    history: [
      byDriver("APPLICANT", "SUBMITTED", "2026-10-28T09:00:00Z"),
      byStaff("SUBMITTED", "UNDER_REVIEW", "2026-10-30T09:00:00Z", "Hanna Bekele"),
      byStaff("UNDER_REVIEW", "APPROVED", "2026-11-02T09:00:00Z", "Hanna Bekele"),
    ],
  });
  ddocs(mekdes.id, { ...allDocs("APPROVED"), DRIVING_LICENCE: { status: "APPROVED", expiresOn: "2027-01-10", uploadedAt: "2026-10-27T08:00:00Z" } });
  state.docs.push(doc(mekdes.id, "DRIVING_LICENCE", "PENDING", { expiresOn: "2031-01-09", uploadedAt: "2026-12-23T12:00:00Z", documentNumber: "AA-0451288" }));

  // 5 · suspended by the expiry job
  const samuel = d(5, "Samuel Bekele", "SUSPENDED", {
    approvedAt: "2026-06-01T09:00:00Z",
    submittedAt: "2026-05-25T09:00:00Z",
    suspensionReason: "DOCUMENT_EXPIRED: THIRD_PARTY_INSURANCE",
    history: [
      byDriver("APPLICANT", "SUBMITTED", "2026-05-25T09:00:00Z"),
      byStaff("SUBMITTED", "UNDER_REVIEW", "2026-05-28T09:00:00Z", "Hanna Bekele"),
      byStaff("UNDER_REVIEW", "APPROVED", "2026-06-01T09:00:00Z", "Hanna Bekele"),
      { from: "APPROVED", to: "SUSPENDED", actorType: "SYSTEM", reason: "DOCUMENT_EXPIRED: THIRD_PARTY_INSURANCE", at: "2026-12-01T00:05:00Z" },
    ],
  });
  ddocs(samuel.id, allDocs("APPROVED"));
  const v5 = vehicle(5, samuel.id, { status: "APPROVED", approvedPassengerSeats: 4, model: "Yaris", colourEn: "Red", colourAm: "ቀይ" });
  vdocs(samuel.id, v5.id, { ...allVehicleDocs("APPROVED"), THIRD_PARTY_INSURANCE: { status: "EXPIRED", expiresOn: "2026-11-30" } });

  // 6 · changes requested; also the second driver on Mekdes's car
  const hirut = d(6, "Hirut Desta", "CHANGES_REQUESTED", {
    reviewNote: "The national ID photo is blurred. Upload a clearer one.",
    history: [
      byDriver("APPLICANT", "SUBMITTED", "2026-12-14T07:00:00Z"),
      byStaff("SUBMITTED", "UNDER_REVIEW", "2026-12-15T07:00:00Z", "Hanna Bekele"),
      byStaff("UNDER_REVIEW", "CHANGES_REQUESTED", "2026-12-15T07:20:00Z", "Hanna Bekele", "The national ID photo is blurred. Upload a clearer one."),
    ],
  });
  ddocs(hirut.id, { PHOTO: "APPROVED", NATIONAL_ID: { status: "REJECTED", rejectionReason: "Blurred; the number can't be read." }, DRIVING_LICENCE: "APPROVED", OPERATING_LICENCE: "APPROVED" });
  const v4 = vehicle(4, mekdes.id, {
    status: "APPROVED",
    approvedPassengerSeats: 4,
    model: "Corolla",
    modelYear: 2018,
    colourEn: "Black",
    colourAm: "ጥቁር",
    drivers: [
      { driverId: mekdes.id, relation: "OWNER", status: "ACTIVE" },
      { driverId: hirut.id, relation: "AUTHORISED_DRIVER", status: "ACTIVE" },
    ],
  });
  vdocs(mekdes.id, v4.id, allVehicleDocs("APPROVED"));
  state.docs.push(doc(hirut.id, "OWNER_AUTHORISATION", "PENDING", { vehicleId: v4.id }));

  // 7 · rejected; 8 · submitted earlier; 9 · still applying
  const kebede = d(7, "Kebede Wolde", "REJECTED", {
    history: [
      byDriver("APPLICANT", "SUBMITTED", "2026-12-01T07:00:00Z"),
      byStaff("SUBMITTED", "UNDER_REVIEW", "2026-12-02T07:00:00Z", "Hanna Bekele"),
      byStaff("UNDER_REVIEW", "REJECTED", "2026-12-02T08:00:00Z", "Hanna Bekele", "The licence belongs to someone else."),
    ],
  });
  ddocs(kebede.id, { PHOTO: "APPROVED", NATIONAL_ID: "APPROVED", DRIVING_LICENCE: { status: "REJECTED", rejectionReason: "The licence belongs to someone else." } });
  const liya = d(8, "Liya Tesfaye", "SUBMITTED", { submittedAt: "2026-12-09T10:20:00Z" });
  ddocs(liya.id, allDocs("PENDING"));
  const v8 = vehicle(8, liya.id, { make: "Suzuki", model: "Dzire", modelYear: 2020, colourEn: "Grey", colourAm: "ግራጫ" });
  vdocs(liya.id, v8.id, allVehicleDocs("PENDING"));
  const bereket = d(9, "Bereket Mulugeta", "APPLICANT");
  ddocs(bereket.id, { PHOTO: "PENDING" });

  state.drivers.push(abebe, tigist, yonas, mekdes, samuel, hirut, kebede, liya, bereket);
  state.vehicles.push(v1, v2, v3, v4, v5, v8);

  // Enough approved drivers and vehicles for more than one page (25).
  const first = ["Alemayehu", "Birtukan", "Chala", "Dagim", "Eden", "Fikru", "Genet", "Haile", "Iman", "Jemal", "Kalkidan", "Lensa", "Mulu"];
  const last = ["Abera", "Bekele", "Desta", "Gebre", "Kassa", "Lemma", "Mengistu", "Negash", "Tadesse", "Worku"];
  for (let i = 0; i < 26; i++) {
    const n = 20 + i;
    const drv = d(n, `${first[i % first.length]} ${last[(i * 3) % last.length]}`, "APPROVED", {
      submittedAt: `2026-09-${String(1 + (i % 28)).padStart(2, "0")}T08:00:00Z`,
      approvedAt: `2026-09-${String(2 + (i % 27)).padStart(2, "0")}T08:00:00Z`,
    });
    ddocs(drv.id, allDocs("APPROVED"));
    const veh = vehicle(n, drv.id, {
      status: "APPROVED",
      approvedPassengerSeats: 4,
      model: ["Vitz", "Corolla", "Yaris", "Dzire"][i % 4],
      make: i % 4 === 3 ? "Suzuki" : "Toyota",
      createdAt: `2026-09-${String(1 + (i % 28)).padStart(2, "0")}T07:00:00Z`,
    });
    vdocs(drv.id, veh.id, allVehicleDocs("APPROVED"));
    state.drivers.push(drv);
    state.vehicles.push(veh);
  }
}

function seedM2(): M2State {
  const state: M2State = { accounts: seedAccounts(), drivers: [], docs: [], vehicles: [], links: new Map() };
  seedVerification(state);
  return state;
}

const g = globalThis as unknown as { __condoAdminMockM2?: M2State };
export const m2db = () => (g.__condoAdminMockM2 ??= seedM2());

export function findAccount(email: string): Account | undefined {
  return m2db().accounts.find((a) => a.email === email);
}

export function accountById(id: string): Account | undefined {
  return m2db().accounts.find((a) => a.id === id);
}

// ---------- read models ----------

const today = () => new Date().toISOString().slice(0, 10);
const nowIso = () => new Date().toISOString();
const plate = (v: MVehicle) => `${v.plateCode} ${v.plateRegion} ${v.plateNumber}`;

function vehiclesOf(state: M2State, driverId: string): MVehicle[] {
  return state.vehicles.filter((v) => v.drivers.some((x) => x.driverId === driverId && x.status === "ACTIVE"));
}

/** The document the checklist shows: the newest one that is not superseded (a renewal before the one in force). */
function latest(list: MDoc[]): MDoc | undefined {
  return list.filter((x) => x.status !== "SUPERSEDED").sort((a, z) => (z.uploadedAt ?? "").localeCompare(a.uploadedAt ?? ""))[0];
}

const publicDoc = (d: MDoc): AdminDocument => ({
  id: d.id,
  status: d.status,
  expiresOn: d.expiresOn,
  rejectionReason: d.rejectionReason,
  uploadedAt: d.uploadedAt,
  documentNumber: d.documentNumber,
  contentType: d.contentType,
  reviewedAt: d.reviewedAt,
  reviewedByName: d.reviewedByName,
});

function vehicleChecklist(state: M2State, v: MVehicle, driverId?: string): ChecklistItem[] {
  const relation = driverId ? v.drivers.find((x) => x.driverId === driverId)?.relation : v.relation;
  const authorised = v.drivers.filter((x) => x.relation === "AUTHORISED_DRIVER" && x.status === "ACTIVE");
  return VEHICLE_DOCS.map((type) => {
    if (type === "OWNER_AUTHORISATION") {
      const who = driverId ?? authorised[0]?.driverId;
      const required = driverId ? relation === "AUTHORISED_DRIVER" : authorised.length > 0;
      const document = who ? latest(state.docs.filter((x) => x.vehicleId === v.id && x.type === type && x.driverId === who)) : undefined;
      return { type, ownerType: "VEHICLE", vehicleId: v.id, required, document: document && publicDoc(document) };
    }
    const document = latest(state.docs.filter((x) => x.vehicleId === v.id && x.type === type));
    return { type, ownerType: "VEHICLE", vehicleId: v.id, required: true, document: document && publicDoc(document) };
  });
}

function driverChecklist(state: M2State, d: MDriver): ChecklistItem[] {
  const own: ChecklistItem[] = DRIVER_DOCS.map((type) => {
    const document = latest(state.docs.filter((x) => x.driverId === d.id && !x.vehicleId && x.type === type));
    return { type, ownerType: "DRIVER", required: true, document: document && publicDoc(document) };
  });
  return [...own, ...vehiclesOf(state, d.id).flatMap((v) => vehicleChecklist(state, v, d.id))];
}

/** Ready-to-show sentences, as the driver backend sends them. */
function blockersOf(state: M2State, d: MDriver): string[] {
  if (d.status === "SUBMITTED") return ["The review hasn't started. Start the review first."];
  if (d.status !== "UNDER_REVIEW") return [];
  const out: string[] = [];
  for (const item of driverChecklist(state, d).filter((i) => i.ownerType === "DRIVER" && i.required)) {
    const label = DOCUMENT_TYPE_LABEL[item.type];
    const doc = item.document;
    if (!doc) out.push(`${label} hasn't been uploaded.`);
    else if (doc.status === "PENDING") out.push(`${label} is waiting for review.`);
    else if (doc.status === "REJECTED") out.push(`${label} was rejected. The driver needs to upload a new one.`);
    else if (doc.status === "EXPIRED" || (doc.expiresOn && doc.expiresOn < today())) out.push(`${label} has expired.`);
  }
  return out;
}

function listItem(state: M2State, d: MDriver): DriverListItem {
  const required = driverChecklist(state, d).filter((i) => i.required);
  const v = vehiclesOf(state, d.id)[0];
  return {
    id: d.id,
    name: d.name,
    phoneMasked: d.phoneMasked,
    operatorType: d.operatorType,
    status: d.status,
    submittedAt: d.submittedAt,
    documentsApproved: required.filter((i) => i.document?.status === "APPROVED").length,
    documentsRequired: required.length,
    vehicle: v ? { plate: plate(v), categoryCode: v.categoryCode } : undefined,
  };
}

function detailOf(state: M2State, d: MDriver): DriverDetail {
  const blockers = blockersOf(state, d);
  const { history, ...rest } = d;
  return {
    ...rest,
    canApprove: d.status === "UNDER_REVIEW" && blockers.length === 0,
    blockers,
    documents: driverChecklist(state, d),
    vehicles: vehiclesOf(state, d.id),
    history: [...history].sort((a, z) => z.at.localeCompare(a.at)),
  };
}

// ---------- paging ----------

const encodeCursor = (offset: number) => Buffer.from(String(offset), "utf8").toString("base64url");
function decodeCursor(cursor: string | null): number | null {
  if (!cursor) return 0;
  const n = Number(Buffer.from(cursor, "base64url").toString("utf8"));
  return Number.isInteger(n) && n >= 0 ? n : null;
}
function pageOf<T>(items: T[], q: URLSearchParams): RawResponse {
  const start = decodeCursor(q.get("cursor"));
  if (start === null) return problem(400, "VALIDATION_FAILED", { detail: "The cursor is not valid." });
  const limit = Math.min(Math.max(Number(q.get("limit") ?? 25) || 25, 1), 100);
  const page = items.slice(start, start + limit);
  return ok({ items: page, nextCursor: start + limit < items.length ? encodeCursor(start + limit) : undefined });
}

// ---------- signed document links ----------

const LINK_TTL_MS = 5 * 60_000;

/** For the dev-only /dev-storage route: the file behind a signed link, or why not. */
export function mockStorageFile(docId: string, sig: string | null): { status: number; contentType?: string; body?: string | Uint8Array } {
  const state = m2db();
  const link = sig ? state.links.get(sig) : undefined;
  if (!link || link.docId !== docId) return { status: 403 };
  if (link.expiresAt < Date.now()) {
    state.links.delete(sig!);
    return { status: 403 };
  }
  const doc = state.docs.find((x) => x.id === docId);
  if (!doc) return { status: 404 };
  const driver = state.drivers.find((x) => x.id === doc.driverId);
  const title = DOCUMENT_TYPE_LABEL[doc.type];
  if (doc.contentType === "application/pdf") return { status: 200, contentType: "application/pdf", body: samplePdf(title, driver?.name ?? "", doc) };
  return { status: 200, contentType: "image/svg+xml", body: sampleSvg(title, driver?.name ?? "", doc) };
}

const esc = (s: string) => s.replace(/[&<>"]/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;" })[c]!);

function sampleSvg(title: string, name: string, doc: MDoc): string {
  const small = Array.from({ length: 6 }, (_, i) => `<text x="48" y="${470 + i * 14}" font-size="9" fill="#5b6b73">Sample document for the dev mock · line ${i + 1} · Issued by the Addis Ababa Transport Bureau. Not a real record.</text>`).join("");
  return `<svg xmlns="http://www.w3.org/2000/svg" width="1000" height="640" viewBox="0 0 1000 640">
<rect width="1000" height="640" rx="24" fill="#f4efe3"/><rect x="24" y="24" width="952" height="592" rx="16" fill="none" stroke="#0f766e" stroke-width="4"/>
<text x="48" y="96" font-family="sans-serif" font-size="40" font-weight="700" fill="#0f2a2e">${esc(title)}</text>
<text x="48" y="140" font-family="sans-serif" font-size="20" fill="#5b6b73">SAMPLE · DEV MOCK</text>
<rect x="48" y="180" width="200" height="240" rx="8" fill="#d9e4e2"/><circle cx="148" cy="270" r="50" fill="#9fb8b4"/><rect x="88" y="330" width="120" height="70" rx="35" fill="#9fb8b4"/>
<text x="290" y="220" font-family="sans-serif" font-size="18" fill="#5b6b73">Name</text><text x="290" y="252" font-family="sans-serif" font-size="28" fill="#0f2a2e">${esc(name)}</text>
<text x="290" y="300" font-family="sans-serif" font-size="18" fill="#5b6b73">Number</text><text x="290" y="332" font-family="monospace" font-size="28" fill="#0f2a2e">${esc(doc.documentNumber ?? "—")}</text>
<text x="290" y="380" font-family="sans-serif" font-size="18" fill="#5b6b73">Expires</text><text x="290" y="412" font-family="sans-serif" font-size="28" fill="#0f2a2e">${esc(doc.expiresOn ?? "—")}</text>
<g font-family="sans-serif">${small}</g></svg>`;
}

function samplePdf(title: string, name: string, doc: MDoc): Uint8Array {
  return pdfOf([`${title} (sample)`, `Name: ${name}`, `Number: ${doc.documentNumber ?? "-"}`, `Expires: ${doc.expiresOn ?? "-"}`, "Dev mock document. Not a real record."]);
}

/** A one-page PDF with these lines, for sample documents and receipts (lib/mock/m4.ts). */
export function pdfOf(lines: string[]): Uint8Array {
  const safe = (s: string) => s.replace(/[^\x20-\x7e]/g, "?").replace(/[\\()]/g, (c) => "\\" + c);
  const stream = `BT /F1 20 Tf 60 760 Td ${lines.map((l, i) => `${i ? "0 -34 Td " : ""}(${safe(l)}) Tj`).join(" ")} ET`;
  const objects = [
    "<< /Type /Catalog /Pages 2 0 R >>",
    "<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
    "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Contents 4 0 R /Resources << /Font << /F1 5 0 R >> >> >>",
    `<< /Length ${stream.length} >>\nstream\n${stream}\nendstream`,
    "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>",
  ];
  let out = "%PDF-1.4\n";
  const offsets: number[] = [];
  objects.forEach((o, i) => {
    offsets.push(out.length);
    out += `${i + 1} 0 obj\n${o}\nendobj\n`;
  });
  const xref = out.length;
  out += `xref\n0 ${objects.length + 1}\n0000000000 65535 f \n${offsets.map((o) => `${String(o).padStart(10, "0")} 00000 n \n`).join("")}`;
  out += `trailer\n<< /Size ${objects.length + 1} /Root 1 0 R >>\nstartxref\n${xref}\n%%EOF\n`;
  return new TextEncoder().encode(out);
}

// ---------- handler ----------

const has = (a: Account, ...roles: StaffRole["role"][]) => a.roles.some((r) => roles.includes(r.role));
const forbidden = (detail: string) => problem(403, "FORBIDDEN", { detail });
const conflict = (detail: string, errors?: FieldError[]) => problem(409, "INVALID_STATE", { detail, errors });

function temporaryPassword(): string {
  const alphabet = "abcdefghjkmnpqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789";
  const bytes = randomBytes(16);
  const chars = Array.from(bytes, (b) => alphabet[b % alphabet.length]).join("");
  return `${chars.slice(0, 4)}-${chars.slice(4, 8)}-${chars.slice(8, 12)}-${chars.slice(12, 16)}`;
}

type Ctx = {
  method: string;
  p: string;
  q: URLSearchParams;
  b: Record<string, unknown>;
  body: unknown;
  me: Account;
  token: string;
  sessions: Map<string, string>;
  communityIds: string[];
};

function revokeSessions(sessions: Map<string, string>, staffId: string, keep?: string) {
  for (const [token, id] of sessions) if (id === staffId && token !== keep) sessions.delete(token);
}

/** M2 endpoints, or null when the path is not one of them. */
export function handleM2(ctx: Ctx): RawResponse | null {
  const state = m2db();
  const { method, p, q, b, me } = ctx;

  // --- own password ---
  if (method === "POST" && p === "/me/password") {
    const current = String(b.currentPassword ?? "");
    const next = String(b.newPassword ?? "");
    const errors: FieldError[] = [];
    if (current !== me.password) errors.push({ field: "currentPassword", message: "is incorrect" });
    if (next.length < 12) errors.push({ field: "newPassword", message: "size must be between 12 and 256" });
    else if (next === current) errors.push({ field: "newPassword", message: "must differ from the current password" });
    if (errors.length) return invalid(errors);
    me.password = next;
    me.mustChangePassword = false;
    revokeSessions(ctx.sessions, me.id, ctx.token);
    return empty(204);
  }

  // --- staff management ---
  if (p === "/staff" || p.startsWith("/staff/")) {
    if (!has(me, "PLATFORM_ADMIN")) return forbidden("Staff management needs the Platform admin role.");
    if (method === "GET" && p === "/staff") return ok([...state.accounts].sort((a, z) => a.fullName.localeCompare(z.fullName)).map(memberOf));
    if (method === "POST" && p === "/staff") {
      const email = String(b.email ?? "").trim().toLowerCase();
      const fullName = String(b.fullName ?? "").trim();
      const roles = Array.isArray(b.roles) ? (b.roles as StaffRole[]) : [];
      const errors: FieldError[] = [];
      if (!/^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(email)) errors.push({ field: "email", message: "must be a well-formed email address" });
      if (!fullName) errors.push({ field: "fullName", message: "must not be blank" });
      errors.push(...roleErrors(roles, ctx.communityIds));
      if (errors.length) return invalid(errors);
      if (state.accounts.some((a) => a.email === email))
        return conflict("Another staff account already uses this email.", [{ field: "email", message: "is already used by another staff account" }]);
      const temp = temporaryPassword();
      const account: Account = {
        id: randomUUID(),
        email,
        fullName,
        status: "ACTIVE",
        mfaEnrolled: false,
        roles: normaliseRoles(roles),
        password: temp,
        mustChangePassword: true,
      };
      state.accounts.push(account);
      return ok({ staff: memberOf(account), temporaryPassword: temp }, 201);
    }
    const m = p.match(/^\/staff\/([^/]+)(\/roles|\/disable|\/enable|\/revoke-sessions|\/reset-mfa|\/reset-password)?$/);
    if (!m) return problem(404, "NOT_FOUND");
    const target = state.accounts.find((a) => a.id === decodeURIComponent(m[1]));
    if (!target) return problem(404, "NOT_FOUND");
    const sub = m[2];
    const self = target.id === me.id;
    const otherActiveAdmins = state.accounts.filter((a) => a.id !== target.id && a.status === "ACTIVE" && has(a, "PLATFORM_ADMIN")).length;
    const lastAdmin = `${target.fullName} is the last active Platform admin. Give another active staff member the Platform admin role first, then try again.`;
    if (!sub && method === "GET") return ok(memberOf(target));
    if (sub === "/roles" && method === "PUT") {
      if (self) return conflict("You can't change your own roles. Ask another Platform admin.");
      const roles = Array.isArray(ctx.body) ? (ctx.body as StaffRole[]) : [];
      const errors = roleErrors(roles, ctx.communityIds);
      if (errors.length) return invalid(errors);
      const next = normaliseRoles(roles);
      if (has(target, "PLATFORM_ADMIN") && target.status === "ACTIVE" && !next.some((r) => r.role === "PLATFORM_ADMIN") && otherActiveAdmins === 0)
        return conflict(lastAdmin);
      target.roles = next;
      revokeSessions(ctx.sessions, target.id);
      return ok(memberOf(target));
    }
    if (method !== "POST") return problem(404, "NOT_FOUND");
    switch (sub) {
      case "/disable":
        if (self) return conflict("You can't disable your own account.");
        if (target.status === "DISABLED") return conflict("This account is already disabled.");
        if (has(target, "PLATFORM_ADMIN") && otherActiveAdmins === 0) return conflict(lastAdmin);
        target.status = "DISABLED";
        revokeSessions(ctx.sessions, target.id);
        return ok(memberOf(target));
      case "/enable":
        if (target.status === "ACTIVE") return conflict("This account is already active.");
        target.status = "ACTIVE";
        return ok(memberOf(target));
      case "/revoke-sessions":
        revokeSessions(ctx.sessions, target.id, self ? ctx.token : undefined);
        return ok(memberOf(target));
      case "/reset-mfa":
        if (self) return conflict("You can't reset your own authenticator here. Ask another Platform admin.");
        target.mfaEnrolled = false;
        revokeSessions(ctx.sessions, target.id);
        return ok(memberOf(target));
      case "/reset-password": {
        if (self) return conflict("You can't reset your own password here. Use Change password instead.");
        const temp = temporaryPassword();
        target.password = temp;
        target.mustChangePassword = true;
        revokeSessions(ctx.sessions, target.id);
        return ok({ temporaryPassword: temp });
      }
    }
    return problem(404, "NOT_FOUND");
  }

  // --- drivers, documents, vehicles ---
  const verification = p === "/drivers" || p.startsWith("/drivers/") || p.startsWith("/documents/") || p === "/vehicles" || p.startsWith("/vehicles/");
  if (!verification) return null;
  const canRead = has(me, "VERIFICATION_OFFICER", "OPERATIONS_MANAGER");
  const canDecide = has(me, "VERIFICATION_OFFICER");
  if (!canRead) return forbidden("Driver and vehicle records need the Verification officer or Operations manager role.");
  const needsOfficer = () => forbidden("This decision needs the Verification officer role.");
  const reasonOf = (field: "reason" | "note") => String(b[field] ?? "").trim();
  const missing = (field: string) => invalid([{ field, message: "must not be blank" }]);

  if (method === "GET" && p === "/drivers/counts") {
    return ok(Object.fromEntries(DRIVER_STATUSES.map((s) => [s, state.drivers.filter((d) => d.status === s).length])));
  }
  if (method === "GET" && p === "/drivers") {
    const status = q.get("status");
    const query = (q.get("query") ?? "").trim().toLowerCase();
    const digits = query.replace(/\D/g, "");
    const items = state.drivers
      .filter((d) => !status || d.status === status)
      .map((d) => listItem(state, d))
      .filter(
        (d) =>
          !query ||
          d.name.toLowerCase().includes(query) ||
          (digits.length >= 2 && d.phoneMasked.replace(/\D/g, "").includes(digits)) ||
          (d.vehicle?.plate.toLowerCase().replace(/\s/g, "").includes(query.replace(/\s/g, "")) ?? false),
      )
      .sort((a, z) => (a.submittedAt ?? "~").localeCompare(z.submittedAt ?? "~") || a.id.localeCompare(z.id));
    return pageOf(items, q);
  }
  const dm = p.match(/^\/drivers\/([^/]+)(\/start-review|\/request-changes|\/approve|\/reject|\/suspend|\/reinstate)?$/);
  if (dm) {
    const d = state.drivers.find((x) => x.id === decodeURIComponent(dm[1]));
    if (!d) return problem(404, "NOT_FOUND");
    const sub = dm[2];
    if (!sub && method === "GET") return ok(detailOf(state, d));
    if (method !== "POST" || !sub) return problem(404, "NOT_FOUND");
    const move = (to: DriverStatus, reason?: string) => {
      d.history.push({ from: d.status, to, reason, actorType: "STAFF", actorName: me.fullName, at: nowIso() });
      d.status = to;
    };
    const from = (...allowed: DriverStatus[]) =>
      allowed.includes(d.status) ? null : conflict(`This application is ${d.status.replace(/_/g, " ").toLowerCase()} now, so this can't be done. Reload to see the latest.`);
    switch (sub) {
      case "/start-review":
        if (!canDecide) return needsOfficer();
        return from("SUBMITTED") ?? (move("UNDER_REVIEW"), ok(detailOf(state, d)));
      case "/request-changes": {
        if (!canDecide) return needsOfficer();
        const note = reasonOf("note");
        if (!note) return missing("note");
        const c = from("UNDER_REVIEW");
        if (c) return c;
        d.reviewNote = note;
        move("CHANGES_REQUESTED", note);
        return ok(detailOf(state, d));
      }
      case "/approve": {
        if (!canDecide) return needsOfficer();
        const c = from("UNDER_REVIEW");
        if (c) return c;
        const blockers = blockersOf(state, d);
        if (blockers.length) return conflict(`The driver can't be approved yet: ${blockers.join(" ")}`);
        d.approvedAt = nowIso();
        d.reviewNote = undefined;
        move("APPROVED");
        return ok(detailOf(state, d));
      }
      case "/reject": {
        if (!canDecide) return needsOfficer();
        const reason = reasonOf("reason");
        if (!reason) return missing("reason");
        const c = from("UNDER_REVIEW");
        if (c) return c;
        d.reviewNote = reason;
        move("REJECTED", reason);
        return ok(detailOf(state, d));
      }
      case "/suspend": {
        const reason = reasonOf("reason");
        if (!reason) return missing("reason");
        const c = from("APPROVED");
        if (c) return c;
        d.suspensionReason = reason;
        move("SUSPENDED", reason);
        return ok(detailOf(state, d));
      }
      case "/reinstate": {
        const c = from("SUSPENDED");
        if (c) return c;
        d.suspensionReason = undefined;
        move("APPROVED");
        return ok(detailOf(state, d));
      }
    }
  }

  const docm = p.match(/^\/documents\/([^/]+)\/(view|approve|reject)$/);
  if (docm) {
    const doc = state.docs.find((x) => x.id === decodeURIComponent(docm[1]));
    if (!doc) return problem(404, "NOT_FOUND");
    if (docm[2] === "view" && method === "GET") {
      const sig = randomBytes(18).toString("base64url");
      const expiresAt = Date.now() + LINK_TTL_MS;
      state.links.set(sig, { docId: doc.id, expiresAt });
      return ok({ url: `/dev-storage/${doc.id}?X-Amz-Signature=${sig}`, contentType: doc.contentType, expiresAt: new Date(expiresAt).toISOString() });
    }
    if (method !== "POST") return problem(404, "NOT_FOUND");
    if (!canDecide) return needsOfficer();
    const driver = state.drivers.find((x) => x.id === doc.driverId)!;
    if (!["UNDER_REVIEW", "APPROVED", "SUSPENDED"].includes(driver.status))
      return conflict(`Documents can be decided while the driver is under review, approved or suspended. This driver is ${driver.status.replace(/_/g, " ").toLowerCase()}.`);
    if (doc.status !== "PENDING") return conflict(`This document was already decided (${doc.status.toLowerCase()}). Reload to see the latest.`);
    if (docm[2] === "approve") {
      const expiresOn = b.expiresOn == null || b.expiresOn === "" ? doc.expiresOn : String(b.expiresOn);
      if (EXPIRY_REQUIRED.includes(doc.type) && !expiresOn) return invalid([{ field: "expiresOn", message: "is required for this document" }]);
      if (expiresOn && !/^\d{4}-\d{2}-\d{2}$/.test(expiresOn)) return invalid([{ field: "expiresOn", message: "must be a date (YYYY-MM-DD)" }]);
      if (expiresOn && expiresOn <= today()) return invalid([{ field: "expiresOn", message: "must be a date in the future" }]);
      // The renewal takes over from the one in force.
      for (const old of state.docs)
        if (old !== doc && old.driverId === doc.driverId && old.type === doc.type && old.vehicleId === doc.vehicleId && old.status === "APPROVED") old.status = "SUPERSEDED";
      Object.assign(doc, { status: "APPROVED", expiresOn, reviewedAt: nowIso(), reviewedByName: me.fullName, rejectionReason: undefined });
      return ok(publicDoc(doc));
    }
    const reason = reasonOf("reason");
    if (!reason) return missing("reason");
    Object.assign(doc, { status: "REJECTED", rejectionReason: reason, reviewedAt: nowIso(), reviewedByName: me.fullName });
    return ok(publicDoc(doc));
  }

  if (method === "GET" && p === "/vehicles") {
    const status = q.get("status");
    const query = (q.get("query") ?? "").trim().toLowerCase().replace(/\s/g, "");
    const items = state.vehicles
      .filter((v) => !status || v.status === status)
      .filter((v) => !query || plate(v).toLowerCase().replace(/\s/g, "").includes(query) || `${v.make}${v.model}`.toLowerCase().includes(query))
      .sort((a, z) => a.createdAt.localeCompare(z.createdAt) || a.id.localeCompare(z.id));
    return pageOf(items, q);
  }
  const vm = p.match(/^\/vehicles\/([^/]+)(\/approve|\/reject|\/suspend|\/reinstate|\/drivers|\/drivers\/[^/]+\/revoke)?$/);
  if (vm) {
    const v = state.vehicles.find((x) => x.id === decodeURIComponent(vm[1]));
    if (!v) return problem(404, "NOT_FOUND");
    const sub = vm[2];
    if (!sub && method === "GET") return ok(v);
    if (method !== "POST" || !sub) return problem(404, "NOT_FOUND");
    const inStatus = (...allowed: VehicleStatus[]) =>
      allowed.includes(v.status) ? null : conflict(`This vehicle is ${v.status.toLowerCase()} now, so this can't be done. Reload to see the latest.`);
    if (sub === "/approve") {
      if (!canDecide) return needsOfficer();
      const seats = Number(b.passengerSeats);
      const max = CATEGORY_MAX[v.categoryCode] ?? 60;
      if (!Number.isInteger(seats) || seats < 1 || seats > max)
        return invalid([{ field: "passengerSeats", message: `must be between 1 and ${max} for a ${v.categoryCode.toLowerCase()}` }]);
      const c = inStatus("PENDING");
      if (c) return c;
      const notApproved = vehicleChecklist(state, v).filter((i) => i.required && i.document?.status !== "APPROVED");
      if (notApproved.length)
        return conflict(`Approve every required document of this vehicle first: ${notApproved.map((i) => DOCUMENT_TYPE_LABEL[i.type]).join(", ")}.`);
      v.status = "APPROVED";
      v.approvedPassengerSeats = seats;
      v.reviewNote = undefined;
      return ok(v);
    }
    if (sub === "/reject") {
      if (!canDecide) return needsOfficer();
      const reason = reasonOf("reason");
      if (!reason) return missing("reason");
      const c = inStatus("PENDING");
      if (c) return c;
      v.status = "REJECTED";
      v.reviewNote = reason;
      return ok(v);
    }
    if (sub === "/suspend") {
      const reason = reasonOf("reason");
      if (!reason) return missing("reason");
      const c = inStatus("APPROVED");
      if (c) return c;
      v.status = "SUSPENDED";
      v.reviewNote = reason;
      return ok(v);
    }
    if (sub === "/reinstate") {
      const c = inStatus("SUSPENDED");
      if (c) return c;
      v.status = "APPROVED";
      v.reviewNote = undefined;
      return ok(v);
    }
    if (sub === "/drivers") {
      if (!canDecide) return needsOfficer();
      const driverId = String(b.driverId ?? "").trim();
      const reason = reasonOf("reason");
      const errors: FieldError[] = [];
      if (!state.drivers.some((d) => d.id === driverId)) errors.push({ field: "driverId", message: "no driver with this id" });
      if (!reason) errors.push({ field: "reason", message: "must not be blank" });
      if (errors.length) return invalid(errors);
      const existing = v.drivers.find((x) => x.driverId === driverId);
      if (existing?.status === "ACTIVE") return conflict("This driver is already linked to the vehicle.");
      if (existing) existing.status = "ACTIVE";
      else v.drivers.push({ driverId, relation: "AUTHORISED_DRIVER", status: "ACTIVE" });
      return ok(v);
    }
    const rm = sub.match(/^\/drivers\/([^/]+)\/revoke$/);
    if (rm) {
      if (!canDecide) return needsOfficer();
      const reason = reasonOf("reason");
      if (!reason) return missing("reason");
      const link = v.drivers.find((x) => x.driverId === decodeURIComponent(rm[1]));
      if (!link) return problem(404, "NOT_FOUND");
      if (link.relation === "OWNER") return conflict("The driver who registered the vehicle can't be unlinked. Suspend the vehicle instead.");
      if (link.status === "REVOKED") return conflict("This driver is already unlinked.");
      link.status = "REVOKED";
      return ok(v);
    }
  }
  return problem(404, "NOT_FOUND");
}

function normaliseRoles(roles: StaffRole[]): StaffRole[] {
  return roles.map((r) => (r.scopeType === "COMMUNITY" ? { role: r.role, scopeType: "COMMUNITY", scopeId: r.scopeId } : { role: r.role, scopeType: "GLOBAL" }));
}

function roleErrors(roles: StaffRole[], communityIds: string[]): FieldError[] {
  const errors: FieldError[] = [];
  roles.forEach((r, i) => {
    if (r.scopeType === "COMMUNITY" && !communityIds.includes(String(r.scopeId ?? ""))) errors.push({ field: `roles[${i}].scopeId`, message: "unknown community" });
    if (r.scopeType === "GLOBAL" && r.scopeId) errors.push({ field: `roles[${i}].scopeId`, message: "must be empty for GLOBAL scope" });
  });
  return errors;
}
