"use client";

import { AlertTriangle, Ban, Check, CheckCircle2, ChevronLeft, Info, MessageSquare, PlayCircle, Undo2, X, XCircle } from "lucide-react";
import Link from "next/link";
import { useState } from "react";

import { RoleNote } from "@/components/role-gate";
import { Banner, Card, cls } from "@/components/ui";
import { driverActionAction } from "@/lib/actions/verification";
import type { DriverAction } from "@/lib/admin-api";
import type { ChecklistItem, DriverDetail, DriverHistoryEntry } from "@/lib/api-types-m2";
import { formatAddisDate, formatAddisDateTime } from "@/lib/format";
import { describeReason, DRIVER_STATUS_LABEL, operatorLabel, t } from "@/lib/strings";

import { ActionButton, type Abilities } from "./action-button";
import { ActionDialog } from "./action-dialog";
import { DriverStatusBadge } from "./badges";
import { DOCUMENT_DECISION_STATUSES, DocumentTable } from "./document-table";
import { DocsMeter } from "./driver-queue";
import { DocumentViewer } from "./document-viewer";
import { VehicleCard } from "./vehicle-card";

/**
 * A02a driver detail (Figma 57:64; states 58:64 suspended, 59:64 request changes, 59:82 reject, 59:101 suspend,
 * 59:123 without the Verification officer role). Only the actions the contract allows in the current status are
 * offered; the ones the person's role can't do stay visible but disabled, saying which role is needed.
 */
export function DriverReview({ driver, can }: { driver: DriverDetail; can: Abilities }) {
  const d = t.drivers;
  const [dialog, setDialog] = useState<DriverAction | null>(null);
  const [viewing, setViewing] = useState<ChecklistItem | null>(null);

  const ownDocs = driver.documents.filter((i) => i.ownerType === "DRIVER");
  const required = driver.documents.filter((i) => i.required);
  const approvedCount = required.filter((i) => i.document?.status === "APPROVED").length;
  const ownApproved = ownDocs.filter((i) => i.required && i.document?.status === "APPROVED").length;
  const ownRequired = ownDocs.filter((i) => i.required).length;
  const decisionsOpen = driver.status === "SUBMITTED" || driver.status === "UNDER_REVIEW";
  const pendingDocs = driver.documents.some((i) => i.document?.status === "PENDING") && DOCUMENT_DECISION_STATUSES.includes(driver.status);
  const suspension = [...driver.history].filter((h) => h.to === "SUSPENDED").sort((a, z) => z.at.localeCompare(a.at))[0];

  const act = (action: DriverAction) => ({ text }: { text: string }) => driverActionAction(driver.id, action, text);

  return (
    <section className="flex flex-col gap-5">
      <header className="flex flex-wrap items-start justify-between gap-4">
        <div className="flex flex-col gap-1">
          <Link href="/drivers" className="inline-flex items-center gap-0.5 text-xs font-semibold text-teal hover:text-teal-dark">
            <ChevronLeft size={14} aria-hidden />
            {d.back}
          </Link>
          <div className="flex flex-wrap items-center gap-2">
            <h1 className="text-2xl font-bold tracking-tight">{driver.name}</h1>
            <DriverStatusBadge status={driver.status} />
          </div>
          <p className="text-[13px] text-muted">
            {operatorLabel(driver.operatorType)} · {driver.phoneMasked}
            {driver.submittedAt ? ` · ${d.field.submitted} ${formatAddisDate(driver.submittedAt)}` : ""}
          </p>
        </div>
        <div className="flex flex-wrap items-center gap-2">
          {driver.status === "SUBMITTED" ? (
            <ActionButton primary icon={<PlayCircle size={16} aria-hidden />} label={d.actions.startReview} allowed={can.decide} needs={can.needsDecide} onClick={() => setDialog("start-review")} />
          ) : null}
          {driver.status === "UNDER_REVIEW" ? (
            <>
              <ActionButton icon={<MessageSquare size={14} aria-hidden />} label={d.actions.requestChanges} allowed={can.decide} needs={can.needsDecide} onClick={() => setDialog("request-changes")} />
              <ActionButton danger icon={<X size={14} aria-hidden />} label={d.actions.reject} allowed={can.decide} needs={can.needsDecide} onClick={() => setDialog("reject")} />
              <ActionButton
                primary
                icon={<Check size={16} aria-hidden />}
                label={d.actions.approve}
                allowed={can.decide && driver.canApprove}
                needs={!can.decide ? can.needsDecide : d.blockersTitle}
                onClick={() => setDialog("approve")}
              />
            </>
          ) : null}
          {driver.status === "APPROVED" ? (
            <ActionButton danger icon={<Ban size={14} aria-hidden />} label={d.actions.suspend} allowed={can.suspend} needs={can.needsSuspend} onClick={() => setDialog("suspend")} />
          ) : null}
          {driver.status === "SUSPENDED" ? (
            <ActionButton primary icon={<Undo2 size={16} aria-hidden />} label={d.actions.reinstate} allowed={can.suspend} needs={can.needsSuspend} onClick={() => setDialog("reinstate")} />
          ) : null}
        </div>
      </header>

      {!can.decide && (decisionsOpen || pendingDocs) ? (
        <RoleNote title={t.verification.needsRole("Verification officer")} body={t.verification.readOnlyBody(can.myRoles)} />
      ) : null}

      {driver.blockers.length ? (
        <Banner tone="warning">
          <AlertTriangle size={18} className="mt-px shrink-0" aria-hidden />
          <span className="flex flex-col gap-1">
            <span className="font-semibold">{d.blockersTitle}</span>
            <ul className="list-disc pl-4 font-normal text-ink">
              {driver.blockers.map((b) => (
                <li key={b}>{b}</li>
              ))}
            </ul>
          </span>
        </Banner>
      ) : driver.status === "UNDER_REVIEW" && driver.canApprove ? (
        <Banner tone="success">
          <CheckCircle2 size={18} className="mt-px shrink-0" aria-hidden />
          <span>{d.approvable}</span>
        </Banner>
      ) : null}

      {driver.status === "SUSPENDED" ? (
        <Banner tone="danger">
          <Ban size={18} className="mt-px shrink-0" aria-hidden />
          <span className="flex flex-col gap-0.5">
            <span className="font-semibold">
              {d.suspendedBanner(suspension ? `on ${formatAddisDate(suspension.at)} · ${actorText(suspension)}` : null)}
            </span>
            {driver.suspensionReason ? <span className="font-normal text-ink">{d.suspendedReason(describeReason(driver.suspensionReason))}</span> : null}
            <span className="font-normal text-ink">{d.suspendedNote}</span>
          </span>
        </Banner>
      ) : driver.status === "CHANGES_REQUESTED" ? (
        <Banner tone="info">
          <Info size={18} className="mt-px shrink-0" aria-hidden />
          <span>{d.changesBanner}</span>
        </Banner>
      ) : driver.status === "REJECTED" ? (
        <Banner tone="danger">
          <XCircle size={18} className="mt-px shrink-0" aria-hidden />
          <span>{d.rejectedBanner}</span>
        </Banner>
      ) : null}

      <div className="flex flex-col gap-4 xl:flex-row xl:items-start">
        <div className="flex min-w-0 flex-1 flex-col gap-4">
          <Card className="overflow-hidden">
            <div className="flex items-center justify-between gap-2 px-4 py-3">
              <h2 className={cls.sectionTitle}>{d.driverDocs}</h2>
              <span className="text-xs text-muted">{d.approvedCount(ownApproved, ownRequired)}</span>
            </div>
            <DocumentTable items={ownDocs} driverStatus={driver.status} canDecide={can.decide} onOpen={setViewing} />
          </Card>
          {driver.vehicles.length ? (
            driver.vehicles.map((v) => (
              <VehicleCard
                key={v.id}
                vehicle={v}
                items={driver.documents.filter((i) => i.vehicleId === v.id)}
                driverStatus={driver.status}
                can={can}
                onOpen={setViewing}
              />
            ))
          ) : (
            <Card className="px-4 py-6 text-center text-[13px] text-muted">{d.noVehicles}</Card>
          )}
        </div>

        <div className="flex w-full shrink-0 flex-col gap-4 xl:w-90">
          <Card className="flex flex-col gap-3 p-4">
            <h2 className={cls.sectionTitle}>{d.application}</h2>
            <dl className="grid grid-cols-[auto_1fr] gap-x-3 gap-y-2 text-[13px]">
              <dt className="text-muted">{d.field.status}</dt>
              <dd>{DRIVER_STATUS_LABEL[driver.status]}</dd>
              <dt className="text-muted">{d.field.operator}</dt>
              <dd>{operatorLabel(driver.operatorType)}</dd>
              <dt className="text-muted">{d.field.licenceGrade}</dt>
              <dd>{driver.licenceGrade ?? "—"}</dd>
              <dt className="text-muted">{d.field.phone}</dt>
              <dd>{driver.phoneMasked}</dd>
              <dt className="text-muted">{d.field.submitted}</dt>
              <dd>{driver.submittedAt ? formatAddisDateTime(driver.submittedAt) : "—"}</dd>
              {driver.approvedAt ? (
                <>
                  <dt className="text-muted">{d.field.approved}</dt>
                  <dd>{formatAddisDateTime(driver.approvedAt)}</dd>
                </>
              ) : null}
              <dt className="text-muted">{d.field.documents}</dt>
              <dd>
                <DocsMeter approved={approvedCount} required={required.length} />
              </dd>
            </dl>
          </Card>
          {driver.reviewNote ? (
            <Card className="flex flex-col gap-2 p-4">
              <h2 className={cls.sectionTitle}>{d.lastNote}</h2>
              <p className="text-[13px] whitespace-pre-line">{driver.reviewNote}</p>
            </Card>
          ) : null}
          <Card className="flex flex-col gap-3 p-4">
            <h2 className={cls.sectionTitle}>{d.history}</h2>
            {driver.history.length ? (
              <ol className="flex flex-col gap-3">
                {driver.history.map((h, i) => (
                  <li key={`${h.at}-${i}`} className="flex gap-2.5">
                    <span className={`mt-1.5 size-2 shrink-0 rounded-full ${i === 0 ? "bg-teal" : "bg-line"}`} aria-hidden />
                    <span className="flex flex-col gap-0.5 text-[13px]">
                      <span className="font-semibold">
                        {h.from ? `${DRIVER_STATUS_LABEL[h.from]} → ` : ""}
                        {DRIVER_STATUS_LABEL[h.to]}
                      </span>
                      <span className="text-xs text-muted">{actorText(h)}</span>
                      {h.reason ? <span className="text-xs text-ink">“{describeReason(h.reason)}”</span> : null}
                      <time dateTime={h.at} className="text-[11px] text-muted">
                        {formatAddisDateTime(h.at)}
                      </time>
                    </span>
                  </li>
                ))}
              </ol>
            ) : (
              <p className="text-[13px] text-muted">{d.noHistory}</p>
            )}
          </Card>
        </div>
      </div>

      <DocumentViewer
        item={viewing}
        driverName={driver.name}
        decidable={!!viewing?.document && can.decide && viewing.document.status === "PENDING" && DOCUMENT_DECISION_STATUSES.includes(driver.status)}
        onClose={() => setViewing(null)}
      />

      <ActionDialog
        open={dialog === "start-review"}
        onClose={() => setDialog(null)}
        id="dlg-start-review"
        icon={<PlayCircle size={20} aria-hidden />}
        title={d.dialog.startReview.title(driver.name)}
        body={d.dialog.startReview.body}
        confirmLabel={d.dialog.startReview.confirm}
        onConfirm={act("start-review")}
      />
      <ActionDialog
        open={dialog === "request-changes"}
        onClose={() => setDialog(null)}
        id="dlg-request-changes"
        icon={<MessageSquare size={20} aria-hidden />}
        title={d.dialog.requestChanges.title(driver.name)}
        body={d.dialog.requestChanges.body}
        text={{ field: "note", label: d.dialog.requestChanges.label, hint: d.dialog.requestChanges.hint }}
        confirmLabel={d.dialog.requestChanges.confirm}
        onConfirm={act("request-changes")}
      />
      <ActionDialog
        open={dialog === "approve"}
        onClose={() => setDialog(null)}
        id="dlg-approve"
        icon={<Check size={20} aria-hidden />}
        title={d.dialog.approve.title(driver.name)}
        body={d.dialog.approve.body}
        confirmLabel={d.dialog.approve.confirm}
        onConfirm={act("approve")}
      />
      <ActionDialog
        open={dialog === "reject"}
        onClose={() => setDialog(null)}
        id="dlg-reject"
        tone="danger"
        icon={<X size={20} aria-hidden />}
        title={d.dialog.reject.title(driver.name)}
        body={d.dialog.reject.body}
        text={{ field: "reason", label: t.verification.reasonLabel, hint: d.dialog.reject.hint }}
        confirmLabel={d.dialog.reject.confirm}
        onConfirm={act("reject")}
      />
      <ActionDialog
        open={dialog === "suspend"}
        onClose={() => setDialog(null)}
        id="dlg-suspend"
        tone="danger"
        icon={<Ban size={20} aria-hidden />}
        title={d.dialog.suspend.title(driver.name)}
        body={d.dialog.suspend.body}
        text={{ field: "reason", label: t.verification.reasonLabel, hint: d.dialog.suspend.hint }}
        confirmLabel={d.dialog.suspend.confirm}
        onConfirm={act("suspend")}
      />
      <ActionDialog
        open={dialog === "reinstate"}
        onClose={() => setDialog(null)}
        id="dlg-reinstate"
        icon={<Undo2 size={20} aria-hidden />}
        title={d.dialog.reinstate.title(driver.name)}
        body={d.dialog.reinstate.body}
        confirmLabel={d.dialog.reinstate.confirm}
        onConfirm={act("reinstate")}
      />
    </section>
  );
}

function actorText(h: DriverHistoryEntry): string {
  if (h.actorType === "USER") return t.drivers.byDriver;
  if (h.actorType === "SYSTEM") return t.drivers.bySystem;
  return h.actorName ?? t.drivers.byStaff;
}
