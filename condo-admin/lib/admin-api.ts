import "server-only";

import { cache } from "react";

import { api, apiFile } from "./api";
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
  StaffRole,
  StaffSession,
} from "./api-types";
import type {
  DriverDocument,
  AdminVehicle,
  CreatedStaff,
  DriverCounts,
  DriverDetail,
  DriverPage,
  DriverQuery,
  DocumentView,
  NewStaffRequest,
  PasswordChangeRequest,
  StaffMember,
  StaffProfile,
  TemporaryPassword,
  VehiclePage,
  VehicleQuery,
} from "./api-types-m2";
import type {
  CommissionRule,
  CommissionRuleRequest,
  DistanceRule,
  DistanceRuleRequest,
  FarePreview,
  FarePreviewRequest,
  FareTable,
  FareTableQuery,
  FareTableRequest,
} from "./api-types-m3a";
import type { LiveRides, RidePage, RideQuery } from "./api-types-m3c";
import type {
  Approval,
  ApprovalQuery,
  ApprovalRejection,
  ApprovalVersion,
  CashLimits,
  CashPosition,
  DriverLimitsRequest,
  DriverPosition,
  EvidenceLink,
  EvidenceRequest,
  EvidenceTicket,
  FinanceChecks,
  FinanceSummary,
  GeneralLimitsRequest,
  Liability,
  LiabilityFilter,
  OverrideRequest,
  Page,
  PositionQuery,
  Refund,
  RefundContact,
  RefundQuery,
  RefundSummary,
  SentRefundRequest,
  SettlementRequest,
  Transaction,
} from "./api-types-m4";
import type {
  Incident,
  IncidentClosing,
  IncidentContacts,
  IncidentPage,
  IncidentSummary,
  ReportedChat,
  SupportCase,
  SupportClosing,
  SupportContacts,
  SupportPage,
  SupportQuery,
  SupportSummary,
  SupportTopic,
} from "./api-types-m7";
import type { GivenPage, RewardAudience, RewardProgramme, RewardProgrammeDetail, RewardProgrammeInput, RewardSummary } from "./api-types-m7c";
import type { ExportPage, ExportRequest, Overview, RouteReport, RouteReportQuery, SeatsByHour } from "./api-types-m7d";
import type {
  AuditPage,
  DataBreach,
  DataBreachChange,
  DataBreachEntry,
  DataBreachPage,
  DataRequest,
  DataRequestAnswer,
  DataRequestPage,
  NewDataRequest,
  Rule,
  RuleChange,
  RuleVersion,
} from "./api-types-m7f";
import type { AuditFilters } from "./settings";
import type { PeakDemandReport, PeakHoursInput, RoutePeakHours, UnmetDemand } from "./api-types-m5";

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
export const getMe = cache(() => api<StaffProfile>("GET", `${A}/me`));

/** The time of this request, once, so a page and what it derives agree on which prices are live. */
export const getNow = cache(async () => Date.now());

/** 204; revokes the person's other sessions and ends `mustChangePassword`. */
export function changeOwnPassword(body: PasswordChangeRequest) {
  return api<void>("POST", `${A}/me/password`, { body });
}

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

// ---------- Drivers and documents (VERIFICATION_OFFICER decides; OPERATIONS_MANAGER reads, suspends, reinstates) ----------

const id = encodeURIComponent;

export function listDrivers(q: DriverQuery) {
  return api<DriverPage>("GET", `${A}/drivers`, { query: q });
}

export const getDriverCounts = cache(() => api<DriverCounts>("GET", `${A}/drivers/counts`));

export const getDriver = cache((driverId: string) => api<DriverDetail>("GET", `${A}/drivers/${id(driverId)}`));

export type DriverAction = "start-review" | "request-changes" | "approve" | "reject" | "suspend" | "reinstate";

/** Every driver decision returns the new detail; 409 INVALID_STATE (with `detail`) when the status moved on. */
export function driverAction(driverId: string, action: DriverAction, body?: { note?: string; reason?: string }) {
  return api<DriverDetail>("POST", `${A}/drivers/${id(driverId)}/${action}`, { body: body ?? {} });
}

/** A short-lived signed link (5 minutes); every call is audited. Fetch it only when the document is opened. */
export function viewDocument(documentId: string) {
  return api<DocumentView>("GET", `${A}/documents/${id(documentId)}/view`);
}

export function approveDocument(documentId: string, expiresOn?: string) {
  return api<DriverDocument>("POST", `${A}/documents/${id(documentId)}/approve`, { body: { expiresOn } });
}

export function rejectDocument(documentId: string, reason: string) {
  return api<DriverDocument>("POST", `${A}/documents/${id(documentId)}/reject`, { body: { reason } });
}

// ---------- Vehicles ----------

export function listVehicles(q: VehicleQuery) {
  return api<VehiclePage>("GET", `${A}/vehicles`, { query: q });
}

export const getVehicle = cache((vehicleId: string) => api<AdminVehicle>("GET", `${A}/vehicles/${id(vehicleId)}`));

/** 409 while the vehicle's required documents are not all approved. */
export function approveVehicle(vehicleId: string, passengerSeats: number) {
  return api<AdminVehicle>("POST", `${A}/vehicles/${id(vehicleId)}/approve`, { body: { passengerSeats } });
}

export function vehicleAction(vehicleId: string, action: "reject" | "suspend" | "reinstate", reason?: string) {
  return api<AdminVehicle>("POST", `${A}/vehicles/${id(vehicleId)}/${action}`, { body: reason === undefined ? {} : { reason } });
}

/** Link a second driver (AUTHORISED_DRIVER) to the vehicle. VERIFICATION_OFFICER; the reason is recorded. */
export function linkVehicleDriver(vehicleId: string, driverId: string, reason: string) {
  return api<AdminVehicle>("POST", `${A}/vehicles/${id(vehicleId)}/drivers`, { body: { driverId, reason } });
}

export function revokeVehicleDriver(vehicleId: string, driverId: string, reason: string) {
  return api<AdminVehicle>("POST", `${A}/vehicles/${id(vehicleId)}/drivers/${id(driverId)}/revoke`, { body: { reason } });
}

// ---------- Staff management (PLATFORM_ADMIN only) ----------

export const listStaff = cache(() => api<StaffMember[]>("GET", `${A}/staff`));

export const getStaffMember = cache((staffId: string) => api<StaffMember>("GET", `${A}/staff/${id(staffId)}`));

/** 201 with the temporary password, which is shown once and never kept. */
export function createStaff(body: NewStaffRequest) {
  return api<CreatedStaff>("POST", `${A}/staff`, { body });
}

/** Revokes that person's sessions. 409 for your own roles or the last active PLATFORM_ADMIN. */
export function replaceStaffRoles(staffId: string, roles: StaffRole[]) {
  return api<StaffMember>("PUT", `${A}/staff/${id(staffId)}/roles`, { body: roles });
}

export type StaffAction = "disable" | "enable" | "revoke-sessions" | "reset-mfa";

export function staffAction(staffId: string, action: StaffAction) {
  return api<StaffMember>("POST", `${A}/staff/${id(staffId)}/${action}`);
}

export function resetStaffPassword(staffId: string) {
  return api<TemporaryPassword>("POST", `${A}/staff/${id(staffId)}/reset-password`);
}

// ---------- Pricing (FINANCE_OFFICER edits and submits; FINANCE_APPROVER decides; OPERATIONS_MANAGER reads) ----------

/** Newest version first. */
export function listFareTables(q: FareTableQuery = {}) {
  return api<FareTable[]>("GET", `${A}/fare-tables`, { query: q });
}

export function getFareTable(tableId: string) {
  return api<FareTable>("GET", `${A}/fare-tables/${id(tableId)}`);
}

export const listDistanceRules = cache(() => api<DistanceRule[]>("GET", `${A}/distance-rules`));

export const listCommissionRules = cache(() => api<CommissionRule[]>("GET", `${A}/commission-rules`));

/** A new DRAFT without an id, else replaces the draft (DRAFT only, 409 otherwise). */
export function saveFareTable(tableId: string | null, body: FareTableRequest) {
  return tableId ? api<FareTable>("PUT", `${A}/fare-tables/${id(tableId)}`, { body }) : api<FareTable>("POST", `${A}/fare-tables`, { body });
}

export function saveDistanceRule(ruleId: string | null, body: DistanceRuleRequest) {
  return ruleId ? api<DistanceRule>("PUT", `${A}/distance-rules/${id(ruleId)}`, { body }) : api<DistanceRule>("POST", `${A}/distance-rules`, { body });
}

export function saveCommissionRule(ruleId: string | null, body: CommissionRuleRequest) {
  return ruleId ? api<CommissionRule>("PUT", `${A}/commission-rules/${id(ruleId)}`, { body }) : api<CommissionRule>("POST", `${A}/commission-rules`, { body });
}

export type PricingKind = "fare-tables" | "distance-rules" | "commission-rules";

/** 403 when approving something you created or submitted; 409 INVALID_STATE (with `detail`) when the status moved on. */
export function pricingAction(kind: PricingKind, ruleId: string, action: "submit" | "approve" | "return", reason?: string) {
  return api<unknown>("POST", `${A}/${kind}/${id(ruleId)}/${action}`, { body: reason === undefined ? {} : { reason } });
}

/** Every allowed section with its price and source. 409 FARE_NOT_AVAILABLE while no rule prices the route. */
export function previewFares(body: FarePreviewRequest) {
  return api<FarePreview>("POST", `${A}/fares/preview`, { body });
}

// ---------- rides ----------

export function listRides(q: RideQuery) {
  return api<RidePage>("GET", `${A}/rides`, { query: q });
}

/** Every ride that is ready to depart or on its way, without pages: the map shows them together. */
export const listLiveRides = () => api<LiveRides>("GET", `${A}/rides/live`);

// ---------- payments: commission on cash rides (FINANCE_OFFICER asks; FINANCE_APPROVER decides) ----------

export const getFinanceSummary = cache(() => api<FinanceSummary>("GET", `${A}/finance/summary`));

/** Most owed first. `query`: a name, or the last 4 digits or more of the phone. */
export function listPositions(q: PositionQuery) {
  return api<Page<CashPosition>>("GET", `${A}/cash-positions`, { query: q });
}

export const getPosition = cache((driverId: string) => api<DriverPosition>("GET", `${A}/cash-positions/${id(driverId)}`));

/** OPEN oldest first, as payments settle them; CLOSED newest first. */
export function listLiabilities(driverId: string, status: LiabilityFilter, cursor?: string, limit?: number) {
  return api<Page<Liability>>("GET", `${A}/cash-positions/${id(driverId)}/liabilities`, { query: { status, cursor, limit } });
}

export function listTransactions(driverId: string, cursor?: string, limit?: number) {
  return api<Page<Transaction>>("GET", `${A}/cash-positions/${id(driverId)}/transactions`, { query: { cursor, limit } });
}

export const getCashLimits = cache(() => api<CashLimits>("GET", `${A}/cash-limits`));

/** TO_SEND: who waits longest first; SENT: the latest first. `query`: a booking code, or the last 4 digits or more of the phone. */
export function listRefunds(q: RefundQuery) {
  return api<Page<Refund>>("GET", `${A}/refunds`, { query: q });
}

export const getRefundSummary = () => api<RefundSummary>("GET", `${A}/refunds/summary`);

/** Audited, every time. */
export const getRefundContact = (refundId: string) => api<RefundContact>("GET", `${A}/refunds/${id(refundId)}/contact`);

/** The receipt of a sent one. Signed for 5 minutes, and audited. */
export const viewRefundEvidence = (refundId: string) => api<EvidenceLink>("GET", `${A}/refunds/${id(refundId)}/evidence`);

/** Done at once, or WAITS_FOR_APPROVAL above the limit for one person. */
export function recordSentRefund(refundId: string, body: SentRefundRequest, idempotencyKey: string) {
  return api<Refund>("POST", `${A}/refunds/${id(refundId)}/sent`, { body, idempotencyKey });
}

export function listApprovals(q: ApprovalQuery) {
  return api<Page<Approval>>("GET", `${A}/approvals`, { query: q });
}

export const getApproval = (approvalId: string) => api<Approval>("GET", `${A}/approvals/${id(approvalId)}`);

/**
 * 403 OWN_REQUEST for your own; 412 PRECONDITION_FAILED when it changed; 409 INVALID_STATE (with `detail`) when somebody
 * was faster, and also when the change itself is no longer possible: then the request is still PENDING.
 */
export function approveApproval(approvalId: string, body: ApprovalVersion, idempotencyKey: string) {
  return api<Approval>("POST", `${A}/approvals/${id(approvalId)}/approve`, { body, idempotencyKey });
}

export function rejectApproval(approvalId: string, body: ApprovalRejection, idempotencyKey: string) {
  return api<Approval>("POST", `${A}/approvals/${id(approvalId)}/reject`, { body, idempotencyKey });
}

/** Only the person who asked; anybody else gets 403 NOT_OWNER. */
export function withdrawApproval(approvalId: string, body: ApprovalVersion, idempotencyKey: string) {
  return api<Approval>("POST", `${A}/approvals/${id(approvalId)}/withdraw`, { body, idempotencyKey });
}

/** A short-lived signed link to the receipt; every call is audited. Fetch it only when the receipt is opened. */
export function viewEvidence(approvalId: string) {
  return api<EvidenceLink>("GET", `${A}/approvals/${id(approvalId)}/evidence`);
}

/** Where the browser may put one receipt of exactly this type and size. */
export function createEvidence(body: EvidenceRequest, idempotencyKey: string) {
  return api<EvidenceTicket>("POST", `${A}/finance/evidence`, { body, idempotencyKey });
}

// Requests answer 202 with the open approval. Nothing changes until somebody else approves it.

export function requestSettlement(driverId: string, body: SettlementRequest, idempotencyKey: string) {
  return api<Approval>("POST", `${A}/cash-positions/${id(driverId)}/settlements`, { body, idempotencyKey });
}

export function requestOverride(driverId: string, body: OverrideRequest, idempotencyKey: string) {
  return api<Approval>("POST", `${A}/cash-positions/${id(driverId)}/override`, { body, idempotencyKey });
}

export function requestDriverLimits(driverId: string, body: DriverLimitsRequest, idempotencyKey: string) {
  return api<Approval>("POST", `${A}/cash-positions/${id(driverId)}/limits`, { body, idempotencyKey });
}

export function requestGeneralLimits(body: GeneralLimitsRequest, idempotencyKey: string) {
  return api<Approval>("POST", `${A}/cash-limits`, { body, idempotencyKey });
}

export function requestCorrection(liabilityId: string, kind: "reversal" | "write-off", reason: string, idempotencyKey: string) {
  return api<Approval>("POST", `${A}/liabilities/${id(liabilityId)}/${kind}`, { body: { reason }, idempotencyKey });
}

export const getChecks = cache(() => api<FinanceChecks>("GET", `${A}/finance/checks`));

export const runChecks = () => api<FinanceChecks>("POST", `${A}/finance/checks/run`);

// ---------- Peak hours and demand (PLATFORM_ADMIN, OPERATIONS_MANAGER; ANALYST reads) ----------

export const listPeakHours = cache(() => api<RoutePeakHours[]>("GET", `${A}/routes/peak-hours`));

/** `windows` null goes back to the usual ones; an empty list means none. */
export function replacePeakHours(routeId: string, body: PeakHoursInput) {
  return api<RoutePeakHours>("PUT", `${A}/routes/${id(routeId)}/peak-hours`, { body });
}

/** `date` in Addis Ababa, 30 days back to 14 ahead. */
export const getPeakDemand = cache((date: string) => api<PeakDemandReport>("GET", `${A}/demand/peak`, { query: { date } }));

export const getUnmetDemand = cache(() => api<UnmetDemand>("GET", `${A}/demand/unmet`));

// ---------- Dashboard and reports (PLATFORM_ADMIN, OPERATIONS_MANAGER, ANALYST); files: exports.* in lib/roles.ts ----------

export const getOverview = cache(() => api<Overview>("GET", `${A}/reports/overview`));

export const getSeatsByHour = cache((date: string) => api<SeatsByHour>("GET", `${A}/reports/hours`, { query: { date } }));

export const getRouteReport = (query: RouteReportQuery) => api<RouteReport>("GET", `${A}/reports/routes`, { query });

/** Files made so far that the person could make, newest first. */
export function listExports(cursor?: string) {
  return api<ExportPage>("GET", `${A}/reports/exports`, { query: { cursor } });
}

export const makeExport = (request: ExportRequest) => apiFile(`${A}/reports/exports`, request);

// ---------- Rules (PLATFORM_ADMIN changes, OPERATIONS_MANAGER reads), audit log (PLATFORM_ADMIN) ----------

export const listRules = () => api<Rule[]>("GET", `${A}/rules`);

export const listRuleVersions = (key: string) => api<RuleVersion[]>("GET", `${A}/rules/${id(key)}/versions`);

/** `version` is the one that was on the screen: a change made meanwhile is not overwritten (409). */
export const changeRule = (key: string, body: RuleChange) => api<Rule>("PUT", `${A}/rules/${id(key)}`, { body });

export const listAuditLog = (filters: AuditFilters, cursor?: string) => api<AuditPage>("GET", `${A}/audit-logs`, { query: { ...filters, cursor } });

// ---------- Data protection (requests: PLATFORM_ADMIN, SUPPORT_AGENT; breaches: PLATFORM_ADMIN) ----------

export const listDataRequests = (open: boolean, cursor?: string) => api<DataRequestPage>("GET", `${A}/data-requests`, { query: { open: String(open), cursor } });

export const addDataRequest = (body: NewDataRequest, idempotencyKey: string) => api<DataRequest>("POST", `${A}/data-requests`, { body, idempotencyKey });

export function answerDataRequest(requestId: string, body: DataRequestAnswer, idempotencyKey: string) {
  return api<DataRequest>("POST", `${A}/data-requests/${id(requestId)}/answer`, { body, idempotencyKey });
}

export const listDataBreaches = (cursor?: string) => api<DataBreachPage>("GET", `${A}/data-breaches`, { query: { cursor } });

export const addDataBreach = (body: DataBreachEntry, idempotencyKey: string) => api<DataBreach>("POST", `${A}/data-breaches`, { body, idempotencyKey });

export const changeDataBreach = (breachId: string, body: DataBreachChange) => api<DataBreach>("PUT", `${A}/data-breaches/${id(breachId)}`, { body });

// ---------- Safety desk (PLATFORM_ADMIN, OPERATIONS_MANAGER, SAFETY_OFFICER) ----------

export const getIncidentSummary = cache(() => api<IncidentSummary>("GET", `${A}/incidents/summary`));

/** Open and handled ones, or closed ones; newest first. */
export function listIncidents(closed: boolean, cursor?: string) {
  return api<IncidentPage>("GET", `${A}/incidents`, { query: { closed: String(closed), cursor } });
}

export const getIncident = cache((incidentId: string) => api<Incident>("GET", `${A}/incidents/${id(incidentId)}`));

/** Full phone numbers; every call is audited. Only when somebody asks for them. */
export function getIncidentContacts(incidentId: string) {
  return api<IncidentContacts>("GET", `${A}/incidents/${id(incidentId)}/contacts`);
}

/** What passenger and driver wrote to each other; every call is audited. Of everybody on the ride when the driver called. */
export function getIncidentChat(incidentId: string) {
  return api<ReportedChat[]>("GET", `${A}/incidents/${id(incidentId)}/chat`);
}

export function takeIncident(incidentId: string) {
  return api<Incident>("POST", `${A}/incidents/${id(incidentId)}/take`);
}

export function addIncidentNote(incidentId: string, note: string) {
  return api<Incident>("POST", `${A}/incidents/${id(incidentId)}/notes`, { body: { note } });
}

/** 409 INVALID_STATE while nobody has taken it. */
export function closeIncident(incidentId: string, body: IncidentClosing) {
  return api<Incident>("POST", `${A}/incidents/${id(incidentId)}/close`, { body });
}

// ---------- Support desk (PLATFORM_ADMIN, OPERATIONS_MANAGER; SUPPORT_AGENT and SAFETY_OFFICER see their own topics) ----------

export const getSupportSummary = cache(() => api<SupportSummary>("GET", `${A}/support-cases/summary`));

/** Who waits longest comes first; answered and closed ones: the latest first. With `query` the other filters do not count. */
export function listSupportCases({ status, desk, mine, query }: SupportQuery, cursor?: string) {
  return api<SupportPage>("GET", `${A}/support-cases`, { query: { status, desk, mine: mine ? "true" : undefined, q: query || undefined, cursor } });
}

export const getSupportCase = cache((caseId: string) => api<SupportCase>("GET", `${A}/support-cases/${id(caseId)}`));

/** Full phone numbers; every call is audited. Only when somebody asks for them. */
export function getSupportContacts(caseId: string) {
  return api<SupportContacts>("GET", `${A}/support-cases/${id(caseId)}/contacts`);
}

/** The same for a report about safety; 404 for any other request. */
export function getSupportCaseChat(caseId: string) {
  return api<ReportedChat[]>("GET", `${A}/support-cases/${id(caseId)}/chat`);
}

export function takeSupportCase(caseId: string) {
  return api<SupportCase>("POST", `${A}/support-cases/${id(caseId)}/take`);
}

/** The user gets a message. */
export function answerSupportCase(caseId: string, text: string) {
  return api<SupportCase>("POST", `${A}/support-cases/${id(caseId)}/messages`, { body: { text } });
}

export function addSupportNote(caseId: string, text: string) {
  return api<SupportCase>("POST", `${A}/support-cases/${id(caseId)}/notes`, { body: { text } });
}

/** It may leave my desk with this. */
export function moveSupportCase(caseId: string, topic: SupportTopic) {
  return api<void>("PUT", `${A}/support-cases/${id(caseId)}/topic`, { body: { topic } });
}

export function closeSupportCase(caseId: string, body: SupportClosing) {
  return api<SupportCase>("POST", `${A}/support-cases/${id(caseId)}/close`, { body });
}

// ---------- Rewards (FINANCE_OFFICER, FINANCE_APPROVER, OPERATIONS_MANAGER) ----------

const programmePath = (programmeId: string) => `${A}/rewards/programmes/${id(programmeId)}`;

/** The current month in Addis Ababa. */
export const getRewardSummary = cache(() => api<RewardSummary>("GET", `${A}/rewards/summary`));

/** Newest first. */
export const listRewardProgrammes = cache((audience: RewardAudience) => api<RewardProgramme[]>("GET", `${A}/rewards/programmes`, { query: { audience } }));

export const getRewardProgramme = cache((programmeId: string) => api<RewardProgrammeDetail>("GET", programmePath(programmeId)));

/** Who received something, newest first. */
export function listGivenRewards(programmeId: string, cursor?: string) {
  return api<GivenPage>("GET", `${programmePath(programmeId)}/given`, { query: { cursor } });
}

export function createRewardProgramme(body: RewardProgrammeInput, idempotencyKey: string) {
  return api<RewardProgrammeDetail>("POST", `${A}/rewards/programmes`, { body, idempotencyKey });
}

/** 412 when the draft is no longer at this version. */
export function updateRewardProgramme(programmeId: string, version: number, body: RewardProgrammeInput) {
  return api<RewardProgrammeDetail>("PUT", programmePath(programmeId), { query: { version: String(version) }, body });
}

export const discardRewardProgramme = (programmeId: string) => api<void>("DELETE", programmePath(programmeId));

export function changeRewardProgramme(programmeId: string, change: "pause" | "resume" | "end", reason: string) {
  return api<RewardProgrammeDetail>("POST", `${programmePath(programmeId)}/${change}`, { body: { reason } });
}

export function requestRewardStart(programmeId: string, version: number, reason: string, idempotencyKey: string) {
  return api<Approval>("POST", `${programmePath(programmeId)}/start-requests`, { body: { version, reason }, idempotencyKey });
}

/** `budgetMinor`: the whole new budget. */
export function requestRewardBudget(programmeId: string, budgetMinor: number, reason: string, idempotencyKey: string) {
  return api<Approval>("POST", `${programmePath(programmeId)}/budget-requests`, { body: { budget: { amountMinor: budgetMinor, currency: "ETB" }, reason }, idempotencyKey });
}

export function requestRewardTakeBack(givenId: string, reason: string, idempotencyKey: string) {
  return api<Approval>("POST", `${A}/rewards/given/${id(givenId)}/take-back-requests`, { body: { reason }, idempotencyKey });
}
