/**
 * M2 admin contract (API §2.9.2 drivers, §2.9.3 staff, §2.9.4 vehicles): friendly names over the generated types
 * in lib/api-schema.d.ts (`npm run api:types`), plus the enum lists and document rules the screens need.
 *
 * Generated nullable members (`?: T | null`) arrive absent rather than null, as everywhere in the API.
 */

import type { components, operations } from "./api-schema";
import type { StaffRole } from "./api-types";

type S = components["schemas"];

// ---------- Enums ----------

export type OperatorType = "LICENSED_RIDE_HAILING_CAR" | "CONTRACT_MINIBUS" | "TAXI" | "PRIVATE_CAR";

export const DRIVER_STATUSES = [
  "APPLICANT",
  "SUBMITTED",
  "UNDER_REVIEW",
  "CHANGES_REQUESTED",
  "APPROVED",
  "REJECTED",
  "SUSPENDED",
  "DEACTIVATED",
] as const;
export type DriverStatus = (typeof DRIVER_STATUSES)[number];

/** A02 queue tabs, in this order, then "All". */
export const DRIVER_QUEUE_TABS = ["SUBMITTED", "UNDER_REVIEW", "CHANGES_REQUESTED", "APPROVED", "SUSPENDED", "REJECTED"] as const satisfies readonly DriverStatus[];

export const VEHICLE_STATUSES = ["PENDING", "APPROVED", "REJECTED", "SUSPENDED", "RETIRED"] as const;
export type VehicleStatus = (typeof VEHICLE_STATUSES)[number];

export type DriverDocumentType = "PHOTO" | "NATIONAL_ID" | "DRIVING_LICENCE" | "OPERATING_LICENCE";
export type VehicleDocumentType = "LIBRE" | "BOLO_INSPECTION" | "THIRD_PARTY_INSURANCE" | "VEHICLE_PHOTO" | "OWNER_AUTHORISATION";
export type DocumentType = DriverDocumentType | VehicleDocumentType;
export type DocumentOwnerType = "DRIVER" | "VEHICLE";
export type DocumentStatus = "AWAITING_UPLOAD" | "PENDING" | "APPROVED" | "REJECTED" | "EXPIRED" | "SUPERSEDED";

/** The contract's rules, mirrored for hints; the API enforces them. operatorType is a plain string in the schema. */
export const EXPIRY_REQUIRED: readonly DocumentType[] = [
  "DRIVING_LICENCE",
  "OPERATING_LICENCE",
  "BOLO_INSPECTION",
  "THIRD_PARTY_INSURANCE",
  "OWNER_AUTHORISATION",
];
export const NUMBER_REQUIRED: readonly DocumentType[] = ["NATIONAL_ID", "DRIVING_LICENCE"];

export type VehicleRelation = "OWNER" | "AUTHORISED_DRIVER";
export type HistoryActorType = "STAFF" | "USER" | "SYSTEM";

// ---------- Drivers and documents (generated: driver backend, API §2.9.2) ----------

export type DriverListItem = S["DriverQueueItem"];
export type DriverPage = S["CursorPageDriverQueueItem"];
/** `GET /admin/v1/drivers/counts`: every status. */
export type DriverCounts = Partial<Record<DriverStatus, number>>;
export type DriverQuery = NonNullable<operations["adminListDrivers"]["parameters"]["query"]>;

export type AdminDocument = S["ReviewDocument"];
export type ChecklistItem = S["ReviewChecklistItem"];
/** `history[]`. `reason` is free text from staff, or `DOCUMENT_EXPIRED: <types>` from the expiry job. */
export type DriverHistoryEntry = S["DriverStatusChange"];
/** `blockers` are ready-to-show sentences; `suspensionReason` as in DriverHistoryEntry.reason. */
export type DriverDetail = S["DriverDetail"];
/** What document approve / reject return. */
export type DriverDocument = S["DriverDocument"];

/** `GET /admin/v1/documents/{id}/view`: signed, valid 5 minutes, audited. Never store it. */
export type DocumentView = S["DocumentLink"];

// ---------- Vehicles (generated: fleet backend) ----------

export type Vehicle = S["Vehicle"];
export type VehicleDriverRef = S["VehicleDriver"];
export type AdminVehicle = S["AdminVehicle"];
export type VehiclePage = S["CursorPageAdminVehicle"];
export type VehicleQuery = NonNullable<operations["adminListVehicles"]["parameters"]["query"]>;
export type NewVehicleDriver = S["NewVehicleDriver"];

// ---------- Staff management, PLATFORM_ADMIN (generated: identity module) ----------

export type StaffRoleName = StaffRole["role"];
export type StaffMember = S["StaffMember"];
export type StaffAccountStatus = StaffMember["status"];
export type NewStaffRequest = S["NewStaff"];
/** 201 from `POST /admin/v1/staff`. The password is shown once and never kept. */
export type CreatedStaff = S["CreatedStaff"];
export type TemporaryPassword = S["StaffTemporaryPassword"];

// ---------- Own account (generated) ----------

export type PasswordChangeRequest = S["StaffPasswordChange"];
/** `mustChangePassword` is true while a temporary password is in use. */
export type StaffProfile = S["StaffProfile"];
