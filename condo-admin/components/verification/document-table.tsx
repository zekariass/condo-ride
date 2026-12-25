"use client";

import type { ChecklistItem, DriverStatus } from "@/lib/api-types-m2";
import { formatAddisDate, formatDay } from "@/lib/format";
import { DOCUMENT_TYPE_LABEL, t } from "@/lib/strings";

import { DocumentStatusBadge, Pill } from "./badges";

/** Driver status in which the API lets an officer decide documents (renewals included). */
export const DOCUMENT_DECISION_STATUSES: DriverStatus[] = ["UNDER_REVIEW", "APPROVED", "SUSPENDED"];

/** Document checklist rows of A02a (driver documents, or one vehicle's). */
export function DocumentTable({
  items,
  driverStatus,
  canDecide,
  onOpen,
}: {
  items: ChecklistItem[];
  driverStatus: DriverStatus;
  canDecide: boolean;
  onOpen: (item: ChecklistItem) => void;
}) {
  const d = t.documents;
  return (
    <div className="overflow-x-auto">
      <table className="w-full text-left text-[13px]">
        <thead className="border-y border-line bg-canvas/60 text-[11px] font-semibold tracking-wide text-muted uppercase">
          <tr>
            <th className="px-4 py-2">{d.col.document}</th>
            <th className="px-4 py-2">{d.col.number}</th>
            <th className="px-4 py-2">{d.col.expires}</th>
            <th className="px-4 py-2">{d.col.status}</th>
            <th className="px-4 py-2">{d.col.reviewed}</th>
            <th className="px-4 py-2">
              <span className="sr-only">{d.view}</span>
            </th>
          </tr>
        </thead>
        <tbody>
          {items.map((item) => {
            const doc = item.document;
            const pending = doc?.status === "PENDING";
            const decidable = canDecide && pending && DOCUMENT_DECISION_STATUSES.includes(driverStatus);
            const expired = doc?.status === "EXPIRED";
            const note = !doc
              ? item.required
                ? null
                : d.notNeeded
              : doc.status === "REJECTED" && doc.rejectionReason
                ? doc.rejectionReason
                : pending && doc.reviewedAt && item.ownerType === "VEHICLE"
                  ? d.recheck
                  : pending && item.ownerType === "DRIVER" && (driverStatus === "APPROVED" || driverStatus === "SUSPENDED")
                    ? d.renewal
                    : !item.required
                      ? d.optional
                      : null;
            const label = DOCUMENT_TYPE_LABEL[item.type];
            return (
              <tr key={`${item.type}-${item.vehicleId ?? ""}`} className={`border-b border-line last:border-0 ${pending ? "bg-amber-light/40" : ""}`}>
                <td className="px-4 py-2.5">
                  <span className="flex flex-col">
                    <span className="font-semibold">{label}</span>
                    {note ? <span className="text-xs text-muted">{note}</span> : null}
                  </span>
                </td>
                <td className="px-4 py-2.5 font-mono text-xs">{doc?.documentNumber ?? "—"}</td>
                <td className={`px-4 py-2.5 whitespace-nowrap ${expired ? "font-semibold text-danger" : ""}`}>{doc?.expiresOn ? formatDay(doc.expiresOn) : "—"}</td>
                <td className="px-4 py-2.5">
                  {doc ? <DocumentStatusBadge status={doc.status} /> : item.required ? <Pill tone="muted">{d.notUploaded}</Pill> : <Pill tone="muted" dot={false}>{d.notNeeded}</Pill>}
                </td>
                <td className="px-4 py-2.5 text-xs whitespace-nowrap text-muted">
                  {doc?.reviewedAt ? `${doc.reviewedByName ? `${doc.reviewedByName} · ` : ""}${formatAddisDate(doc.reviewedAt)}` : "—"}
                </td>
                <td className="px-4 py-2.5 text-right">
                  {doc ? (
                    <button
                      type="button"
                      onClick={() => onOpen(item)}
                      aria-label={`${decidable ? d.review : d.view}: ${label}`}
                      className="text-xs font-semibold text-teal hover:text-teal-dark focus-visible:outline-2 focus-visible:outline-teal"
                    >
                      {decidable ? d.review : d.view}
                    </button>
                  ) : null}
                </td>
              </tr>
            );
          })}
        </tbody>
      </table>
    </div>
  );
}
