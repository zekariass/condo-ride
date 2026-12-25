import type { DocumentStatus, DriverStatus, VehicleStatus } from "@/lib/api-types-m2";
import { DOCUMENT_STATUS_LABEL, DRIVER_STATUS_LABEL, VEHICLE_STATUS_LABEL } from "@/lib/strings";

type Tone = "success" | "warning" | "danger" | "info" | "muted";

const TONE: Record<Tone, string> = {
  success: "bg-success-light text-success",
  warning: "bg-amber-light text-amber-dark",
  danger: "bg-danger-light text-danger",
  info: "bg-teal-bg text-teal-dark",
  muted: "bg-canvas text-muted",
};

export function Pill({ tone, children, dot = true }: { tone: Tone; children: React.ReactNode; dot?: boolean }) {
  return (
    <span className={`inline-flex shrink-0 items-center gap-1 rounded-lg px-2 py-1 text-[11px] leading-none font-semibold whitespace-nowrap ${TONE[tone]}`}>
      {dot ? <span className="size-1.5 rounded-full bg-current" aria-hidden /> : null}
      {children}
    </span>
  );
}

const DRIVER_TONE: Record<DriverStatus, Tone> = {
  APPLICANT: "muted",
  SUBMITTED: "info",
  UNDER_REVIEW: "warning",
  CHANGES_REQUESTED: "warning",
  APPROVED: "success",
  REJECTED: "danger",
  SUSPENDED: "danger",
  DEACTIVATED: "muted",
};

export function DriverStatusBadge({ status }: { status: DriverStatus }) {
  return <Pill tone={DRIVER_TONE[status]}>{DRIVER_STATUS_LABEL[status]}</Pill>;
}

const VEHICLE_TONE: Record<VehicleStatus, Tone> = {
  PENDING: "warning",
  APPROVED: "success",
  REJECTED: "danger",
  SUSPENDED: "danger",
  RETIRED: "muted",
};

export function VehicleStatusBadge({ status }: { status: VehicleStatus }) {
  return <Pill tone={VEHICLE_TONE[status]}>{VEHICLE_STATUS_LABEL[status]}</Pill>;
}

const DOCUMENT_TONE: Record<DocumentStatus, Tone> = {
  AWAITING_UPLOAD: "muted",
  PENDING: "warning",
  APPROVED: "success",
  REJECTED: "danger",
  EXPIRED: "danger",
  SUPERSEDED: "muted",
};

export function DocumentStatusBadge({ status }: { status: DocumentStatus }) {
  return <Pill tone={DOCUMENT_TONE[status]}>{DOCUMENT_STATUS_LABEL[status]}</Pill>;
}

export function PlateChip({ plate }: { plate: string }) {
  return (
    <span className="inline-flex shrink-0 items-center rounded-md border border-ink/20 bg-white px-1.5 py-0.5 font-mono text-[12px] font-semibold tracking-wide whitespace-nowrap text-ink">
      {plate}
    </span>
  );
}
