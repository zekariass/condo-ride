"use client";

import { AlertCircle, ChevronLeft, ChevronRight, Link2, Unlink } from "lucide-react";
import Link from "next/link";
import { useState, useTransition } from "react";

import { Modal } from "@/components/modal";
import { RoleNote } from "@/components/role-gate";
import { describedBy } from "@/components/routes/field";
import { Banner, Card, cls } from "@/components/ui";
import { linkVehicleDriverAction, revokeVehicleDriverAction } from "@/lib/actions/verification";
import type { ActionError } from "@/lib/api";
import type { AdminVehicle, ChecklistItem, DriverStatus, VehicleDriverRef } from "@/lib/api-types-m2";
import { formatAddisDate, formatPlate, initials } from "@/lib/format";
import { DRIVER_STATUS_LABEL, t, VEHICLE_STATUS_LABEL } from "@/lib/strings";

import { ActionButton, type Abilities } from "./action-button";
import { ActionDialog, problemText } from "./action-dialog";
import { Pill, VehicleStatusBadge } from "./badges";
import { DOCUMENT_DECISION_STATUSES, DocumentTable } from "./document-table";
import { DocumentViewer } from "./document-viewer";
import { VehicleDecisions } from "./vehicle-card";

export type VehicleDriverRow = VehicleDriverRef & { name?: string; driverStatus?: DriverStatus };
/** Documents of this vehicle, grouped by the driver whose page they come from (the API has them there). */
export type VehicleDocGroup = { driverId: string; driverName: string; driverStatus: DriverStatus; items: ChecklistItem[] };

/** A05a vehicle detail (Figma 62:64): details, documents, drivers with link / unlink, suspend / reinstate. */
export function VehicleDetail({ vehicle, drivers, groups, can }: { vehicle: AdminVehicle; drivers: VehicleDriverRow[]; groups: VehicleDocGroup[]; can: Abilities }) {
  const v = t.vehicles;
  const plate = formatPlate(vehicle);
  const [viewing, setViewing] = useState<{ item: ChecklistItem; group: VehicleDocGroup } | null>(null);
  const [linking, setLinking] = useState(false);
  const [revoking, setRevoking] = useState<VehicleDriverRow | null>(null);
  const required = groups.flatMap((g) => g.items).filter((i) => i.required);
  const docsApproved = groups.length ? required.every((i) => i.document?.status === "APPROVED") : undefined;
  const recheck = groups.some((g) => g.items.some((i) => i.document?.status === "PENDING" && !!i.document.reviewedAt));

  const details: [string, React.ReactNode][] = [
    [v.field.make, vehicle.make],
    [v.field.model, vehicle.model],
    [v.field.year, vehicle.modelYear],
    [
      v.field.colour,
      <>
        {vehicle.colourEn}
        {vehicle.colourAm ? (
          <>
            {" · "}
            <span lang="am">{vehicle.colourAm}</span>
          </>
        ) : null}
      </>,
    ],
    [v.field.category, vehicle.categoryCode],
    [v.field.relation, v.relation[vehicle.relation]],
    [v.field.plate, `${vehicle.plateCode} · ${vehicle.plateRegion} · ${vehicle.plateNumber}`],
    [v.field.seats, vehicle.approvedPassengerSeats ?? "—"],
    [v.field.status, VEHICLE_STATUS_LABEL[vehicle.status]],
    [v.field.added, formatAddisDate(vehicle.createdAt)],
  ];

  return (
    <section className="flex flex-col gap-5">
      <header className="flex flex-wrap items-start justify-between gap-4">
        <div className="flex flex-col gap-1">
          <Link href="/vehicles" className="inline-flex items-center gap-0.5 text-xs font-semibold text-teal hover:text-teal-dark">
            <ChevronLeft size={14} aria-hidden />
            {v.back}
          </Link>
          <div className="flex flex-wrap items-center gap-2">
            <h1 className="font-mono text-2xl font-bold tracking-tight">{plate}</h1>
            <VehicleStatusBadge status={vehicle.status} />
          </div>
          <p className="text-[13px] text-muted">
            {vehicle.make} {vehicle.model} {vehicle.modelYear} · {vehicle.colourEn} · {vehicle.categoryCode}
          </p>
        </div>
        <div className="flex flex-wrap items-center gap-2">
          <VehicleDecisions vehicle={vehicle} can={can} docsApproved={docsApproved} recheck={recheck} />
        </div>
      </header>

      {!can.decide && vehicle.status === "PENDING" ? <RoleNote title={t.verification.needsRole("Verification officer")} body={t.verification.readOnlyBody(can.myRoles)} /> : null}
      {vehicle.status === "SUSPENDED" && vehicle.reviewNote ? (
        <Banner tone="danger">
          <AlertCircle size={18} className="mt-px shrink-0" aria-hidden />
          <span>
            {v.field.suspensionReason}: {vehicle.reviewNote}
          </span>
        </Banner>
      ) : null}

      <div className="flex flex-col gap-4 xl:flex-row xl:items-start">
        <div className="flex min-w-0 flex-1 flex-col gap-4">
          <Card className="flex flex-col gap-3 p-4">
            <h2 className={cls.sectionTitle}>{v.details}</h2>
            <dl className="grid grid-cols-1 gap-x-6 gap-y-3 text-[13px] sm:grid-cols-2 lg:grid-cols-3">
              {details.map(([label, value]) => (
                <div key={label} className="flex flex-col gap-0.5">
                  <dt className="text-xs text-muted">{label}</dt>
                  <dd className="font-medium">{value}</dd>
                </div>
              ))}
              {vehicle.reviewNote && vehicle.status !== "SUSPENDED" ? (
                <div className="flex flex-col gap-0.5 sm:col-span-2 lg:col-span-3">
                  <dt className="text-xs text-muted">{v.field.note}</dt>
                  <dd>{vehicle.reviewNote}</dd>
                </div>
              ) : null}
            </dl>
          </Card>
          <Card className="overflow-hidden">
            <div className="flex items-center justify-between gap-2 px-4 py-3">
              <h2 className={cls.sectionTitle}>{t.drivers.vehicleDocs}</h2>
              <span className="text-xs text-muted">{t.drivers.approvedCount(required.filter((i) => i.document?.status === "APPROVED").length, required.length)}</span>
            </div>
            {groups.length ? (
              groups.map((g) => (
                <div key={g.driverId}>
                  {groups.length > 1 ? <p className="border-t border-line px-4 pt-3 pb-1 text-xs font-semibold text-muted">{g.driverName}</p> : null}
                  <DocumentTable items={g.items} driverStatus={g.driverStatus} canDecide={can.decide} onOpen={(item) => setViewing({ item, group: g })} />
                </div>
              ))
            ) : (
              <p className="border-t border-line px-4 py-4 text-[13px] text-muted">{v.documentsVia}</p>
            )}
          </Card>
        </div>

        <div className="flex w-full shrink-0 flex-col gap-4 xl:w-90">
          <Card className="flex flex-col gap-3 p-4">
            <div className="flex items-center justify-between gap-2">
              <h2 className={cls.sectionTitle}>{v.drivers}</h2>
              <ActionButton icon={<Link2 size={14} aria-hidden />} label={v.link} allowed={can.decide} needs={can.needsDecide} onClick={() => setLinking(true)} />
            </div>
            {drivers.length ? (
              <ul className="flex flex-col divide-y divide-line">
                {drivers.map((r) => (
                  <li key={r.driverId} className="flex items-center gap-2.5 py-2.5">
                    <span className="flex size-8 shrink-0 items-center justify-center rounded-full bg-teal-bg text-xs font-semibold text-teal-dark" aria-hidden>
                      {r.name ? initials(r.name) : "?"}
                    </span>
                    <Link href={`/drivers/${r.driverId}`} className="flex min-w-0 flex-1 flex-col hover:text-teal-dark">
                      <span className="truncate text-[13px] font-semibold">{r.name ?? v.openDriver}</span>
                      <span className="text-xs text-muted">
                        {v.relation[r.relation]}
                        {r.driverStatus ? ` · ${DRIVER_STATUS_LABEL[r.driverStatus]}` : ""}
                      </span>
                    </Link>
                    <Pill tone={r.status === "ACTIVE" ? "success" : "muted"}>{v.driverLink[r.status]}</Pill>
                    {r.relation === "AUTHORISED_DRIVER" && r.status === "ACTIVE" ? (
                      <button type="button" onClick={() => setRevoking(r)} disabled={!can.decide} title={can.decide ? v.revoke : can.needsDecide} className={cls.iconBtn}>
                        <Unlink size={14} aria-hidden />
                        <span className="sr-only">
                          {v.revoke} {r.name ?? r.driverId}
                        </span>
                      </button>
                    ) : (
                      <ChevronRight size={16} className="text-muted" aria-hidden />
                    )}
                  </li>
                ))}
              </ul>
            ) : (
              <p className="text-[13px] text-muted">{v.noDrivers}</p>
            )}
          </Card>
          <Card className="p-4 text-[13px] text-muted">{v.help}</Card>
        </div>
      </div>

      <DocumentViewer
        item={viewing?.item ?? null}
        driverName={viewing?.group.driverName ?? ""}
        decidable={!!viewing?.item.document && can.decide && viewing.item.document.status === "PENDING" && DOCUMENT_DECISION_STATUSES.includes(viewing.group.driverStatus)}
        onClose={() => setViewing(null)}
      />
      <LinkDriverDialog open={linking} onClose={() => setLinking(false)} vehicleId={vehicle.id} />
      <ActionDialog
        open={!!revoking}
        onClose={() => setRevoking(null)}
        id="dlg-unlink"
        tone="danger"
        icon={<Unlink size={20} aria-hidden />}
        title={`${v.revokeTitle} · ${revoking?.name ?? ""}`}
        body={v.revokeBody}
        text={{ field: "reason", label: t.verification.reasonLabel, maxLength: 500 }}
        confirmLabel={v.revokeConfirm}
        onConfirm={({ text }) => revokeVehicleDriverAction(vehicle.id, revoking!.driverId, text)}
      />
    </section>
  );
}

function LinkDriverDialog({ open, onClose, vehicleId }: { open: boolean; onClose: () => void; vehicleId: string }) {
  return (
    <Modal open={open} onClose={onClose} labelledBy="dlg-link-title">
      <LinkDriverForm onClose={onClose} vehicleId={vehicleId} />
    </Modal>
  );
}

function LinkDriverForm({ onClose, vehicleId }: { onClose: () => void; vehicleId: string }) {
  const v = t.vehicles;
  const [driverId, setDriverId] = useState("");
  const [reason, setReason] = useState("");
  const [error, setError] = useState<ActionError | null>(null);
  const [pending, start] = useTransition();
  const idError = error?.fieldErrors?.driverId;
  const reasonError = error?.fieldErrors?.reason;
  const other = error && !idError && !reasonError ? problemText(error) : null;

  function submit(e: React.FormEvent) {
    e.preventDefault();
    setError(null);
    start(async () => {
      const res = await linkVehicleDriverAction(vehicleId, driverId, reason);
      if (res.ok) onClose();
      else setError(res);
    });
  }

  return (
    <form onSubmit={submit} className="flex flex-col gap-4" noValidate>
      <div className="flex items-center gap-3">
        <span className="flex size-9 items-center justify-center rounded-control bg-teal-bg text-teal">
          <Link2 size={20} aria-hidden />
        </span>
        <h2 id="dlg-link-title" className="text-base font-bold">
          {v.linkTitle}
        </h2>
      </div>
      <p className="text-[13px]">{v.linkBody}</p>
      <div className="flex flex-col gap-1.5">
        <label htmlFor="link-driver-id" className={cls.label}>
          {v.driverId}
        </label>
        <input
          id="link-driver-id"
          value={driverId}
          onChange={(e) => setDriverId(e.target.value)}
          autoComplete="off"
          spellCheck={false}
          aria-invalid={!!idError || undefined}
          aria-describedby={describedBy("link-driver-id", idError, v.driverIdHint)}
          className={`${cls.input} font-mono`}
          autoFocus
        />
        {idError ? (
          <p id="link-driver-id-error" className="text-xs font-medium text-danger">
            {idError}
          </p>
        ) : (
          <p id="link-driver-id-hint" className="text-xs text-muted">
            {v.driverIdHint}
          </p>
        )}
      </div>
      <div className="flex flex-col gap-1.5">
        <label htmlFor="link-reason" className={cls.label}>
          {t.verification.reasonLabel}
        </label>
        <textarea
          id="link-reason"
          value={reason}
          onChange={(e) => setReason(e.target.value)}
          rows={3}
          maxLength={500}
          aria-invalid={!!reasonError || undefined}
          aria-describedby={reasonError ? "link-reason-error" : undefined}
          className={`${cls.input} h-auto py-2`}
        />
        {reasonError ? (
          <p id="link-reason-error" className="text-xs font-medium text-danger">
            {reasonError}
          </p>
        ) : null}
      </div>
      {other ? (
        <Banner tone="danger">
          <AlertCircle size={18} className="mt-px shrink-0" aria-hidden />
          <span>{other}</span>
        </Banner>
      ) : null}
      <div className="flex justify-end gap-2">
        <button type="button" onClick={onClose} className={`${cls.btnSecondary} h-10 text-[13px]`}>
          {t.common.cancel}
        </button>
        <button type="submit" disabled={pending} className={cls.btnPrimary}>
          {pending ? t.common.saving : v.linkConfirm}
        </button>
      </div>
    </form>
  );
}
