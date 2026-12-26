/** M7d reports (API §2.9.13): friendly names over the generated types in lib/api-schema.d.ts (`npm run api:types`). Only numbers. */

import type { components, operations } from "./api-schema";

type S = components["schemas"];

/** Today and the same weekday last week at the same time of the day. */
export type Overview = S["DashboardOverview"];
export type OverviewMoment = S["DashboardMoment"];
export type HourSeats = S["DashboardHour"];
export type SeatsByHour = S["DashboardHours"];

export type RouteReport = S["RouteReport"];
/** Percentages are absent when there is nothing to divide by; people when their searches are not kept any more. */
export type ReportFigures = S["ReportFigures"];
export type ReportRoute = S["ReportRoute"];
export type RouteReportQuery = NonNullable<operations["adminGetRouteReport"]["parameters"]["query"]>;
export type ReportTime = NonNullable<RouteReportQuery["time"]>;

export type ExportKind = S["ExportRequest"]["kind"];
export type ExportRequest = S["ExportRequest"];
export type ExportEntry = S["ExportEntry"];
export type ExportPage = { items: ExportEntry[]; nextCursor?: string };

export const REPORT_TIMES: ReportTime[] = ["ALL", "PEAK", "OFF_PEAK"];
export const TRANSPORT_EXPORTS: ExportKind[] = ["TRIPS", "VEHICLES", "DRIVERS", "POSITIONS"];
export const FINANCE_EXPORTS: ExportKind[] = ["DRIVER_EARNINGS"];
