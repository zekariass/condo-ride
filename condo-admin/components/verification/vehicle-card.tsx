"use client";

import { Ban, Check, ExternalLink, Undo2, X } from "lucide-react";
import Link from "next/link";
import { useState } from "react";

import { Card, cls } from "@/components/ui";
import { approveVehicleAction, vehicleActionAction } from "@/lib/actions/verification";
import type { AdminVehicle, ChecklistItem, DriverStatus } from "@/lib/api-types-m2";
import { formatPlate } from "@/lib/format";
import { t } from "@/lib/strings";

import { ActionDialog } from "./action-dialog";
import { PlateChip, VehicleStatusBadge } from "./badges";
import { DocumentTable } from "./document-table";
import { ActionButton, type Abilities } from "./action-button";

const CATEGORY_SEATS: Record<string, number> = { CAR: 4, MINIBUS: 12 };

/** One vehicle of the driver (A02a vehicle card): its documents and the vehicle decision. */
export function VehicleCard({
  vehicle,
  items,
  driverStatus,
  can,
  onOpen,
}: {
  vehicle: AdminVehicle;
  items: ChecklistItem[];
  driverStatus: DriverStatus;
  can: Abilities;
  onOpen: (item: ChecklistItem) => void;
}) {
  const v = t.vehicles;
  const notApproved = items.filter((i) => i.required && i.document?.status !== "APPROVED");
  return (
    <Card className="overflow-hidden">
      <div className="flex flex-wrap items-center gap-2 px-4 py-3">
        <h2 className={`${cls.sectionTitle} mr-1`}>
          {vehicle.make} {vehicle.model} {vehicle.modelYear} · {vehicle.colourEn}
        </h2>
        <PlateChip plate={formatPlate(vehicle)} />
        <VehicleStatusBadge status={vehicle.status} />
        <Link href={`/vehicles/${vehicle.id}`} className="ml-auto inline-flex items-center gap-1 text-xs font-semibold text-teal hover:text-teal-dark">
          {v.open}
          <ExternalLink size={12} aria-hidden />
        </Link>
      </div>
      <DocumentTable items={items} driverStatus={driverStatus} canDecide={can.decide} onOpen={onOpen} />
      <div className="flex flex-wrap items-center justify-end gap-2 border-t border-line px-4 py-3">
        <VehicleDecisions vehicle={vehicle} can={can} docsApproved={notApproved.length === 0} recheck={items.some((i) => i.document?.status === "PENDING" && !!i.document.reviewedAt)} />
      </div>
    </Card>
  );
}

/**
 * The decisions a vehicle allows in its status: approve with passenger seats or reject while PENDING
 * (VERIFICATION_OFFICER), suspend while APPROVED and reinstate while SUSPENDED (also OPERATIONS_MANAGER).
 */
export function VehicleDecisions({
  vehicle,
  can,
  docsApproved,
  recheck,
}: {
  vehicle: AdminVehicle;
  can: Abilities;
  /** Every required vehicle document approved, when known (the API checks anyway). */
  docsApproved?: boolean;
  recheck?: boolean;
}) {
  const v = t.vehicles;
  const [dialog, setDialog] = useState<"approve" | "reject" | "suspend" | "reinstate" | null>(null);
  const plate = formatPlate(vehicle);
  const close = () => setDialog(null);

  return (
    <>
      {vehicle.status === "PENDING" ? (
        <>
          <span className="mr-auto text-xs text-muted">{recheck ? v.recheck : docsApproved === false ? v.approveFirst : ""}</span>
          <ActionButton danger icon={<X size={14} aria-hidden />} label={v.reject} allowed={can.decide} needs={can.needsDecide} onClick={() => setDialog("reject")} />
          <ActionButton
            primary
            icon={<Check size={16} aria-hidden />}
            label={v.approve}
            allowed={can.decide && docsApproved !== false}
            needs={!can.decide ? can.needsDecide : v.approveFirst}
            onClick={() => setDialog("approve")}
          />
        </>
      ) : vehicle.status === "APPROVED" ? (
        <>
          <span className="mr-auto text-xs text-muted">{vehicle.approvedPassengerSeats != null ? v.approvedFor(vehicle.approvedPassengerSeats) : ""}</span>
          <ActionButton danger icon={<Ban size={14} aria-hidden />} label={v.suspend} allowed={can.suspend} needs={can.needsSuspend} onClick={() => setDialog("suspend")} />
        </>
      ) : vehicle.status === "SUSPENDED" ? (
        <>
          <span className="mr-auto text-xs text-muted">{vehicle.reviewNote ? `${v.field.suspensionReason}: ${vehicle.reviewNote}` : ""}</span>
          <ActionButton primary icon={<Undo2 size={16} aria-hidden />} label={v.reinstate} allowed={can.suspend} needs={can.needsSuspend} onClick={() => setDialog("reinstate")} />
        </>
      ) : vehicle.reviewNote ? (
        <span className="mr-auto text-xs text-muted">
          {v.field.note}: {vehicle.reviewNote}
        </span>
      ) : null}

      <ActionDialog
        open={dialog === "approve"}
        onClose={close}
        id={`dlg-vehicle-approve-${vehicle.id}`}
        icon={<Check size={20} aria-hidden />}
        title={v.dialog.approve(plate)}
        body={v.dialog.approveBody}
        number={{ field: "passengerSeats", label: v.seats, hint: v.seatsHint, min: 1, max: 60, initial: vehicle.approvedPassengerSeats ?? CATEGORY_SEATS[vehicle.categoryCode] }}
        confirmLabel={v.approve}
        onConfirm={({ number }) => approveVehicleAction(vehicle.id, number)}
      />
      <ActionDialog
        open={dialog === "reject"}
        onClose={close}
        id={`dlg-vehicle-reject-${vehicle.id}`}
        tone="danger"
        icon={<X size={20} aria-hidden />}
        title={v.dialog.reject(plate)}
        body={v.dialog.rejectBody}
        text={{ field: "reason", label: t.verification.reasonLabel, hint: t.verification.driverSees, maxLength: 500 }}
        confirmLabel={v.reject}
        onConfirm={({ text }) => vehicleActionAction(vehicle.id, "reject", text)}
      />
      <ActionDialog
        open={dialog === "suspend"}
        onClose={close}
        id={`dlg-vehicle-suspend-${vehicle.id}`}
        tone="danger"
        icon={<Ban size={20} aria-hidden />}
        title={v.dialog.suspend(plate)}
        body={v.dialog.suspendBody}
        text={{ field: "reason", label: t.verification.reasonLabel, hint: t.verification.driverSees, maxLength: 500 }}
        confirmLabel={v.suspend}
        onConfirm={({ text }) => vehicleActionAction(vehicle.id, "suspend", text)}
      />
      <ActionDialog
        open={dialog === "reinstate"}
        onClose={close}
        id={`dlg-vehicle-reinstate-${vehicle.id}`}
        icon={<Undo2 size={20} aria-hidden />}
        title={v.dialog.reinstate(plate)}
        body={v.dialog.reinstateBody}
        confirmLabel={v.reinstate}
        onConfirm={() => vehicleActionAction(vehicle.id, "reinstate")}
      />
    </>
  );
}
