import { AlertCircle, Inbox } from "lucide-react";
import type { ReactNode } from "react";

import type { DirectionType, RouteStatus } from "@/lib/api-types";
import { DIRECTION_LABEL, STATUS_LABEL } from "@/lib/strings";

/** Shared class names, from the A01–A03 frames (Figma JF5ua71Lp0QpCaSaQte2sj). */
export const cls = {
  input:
    "h-10 w-full rounded-control border border-line bg-white px-3 text-sm font-medium text-ink placeholder:font-normal placeholder:text-muted/70 focus:border-teal focus:outline-none focus:ring-2 focus:ring-teal/20 disabled:bg-canvas disabled:text-muted aria-invalid:border-danger",
  label: "text-xs font-medium text-muted",
  btnPrimary:
    "inline-flex h-10 items-center justify-center gap-1.5 whitespace-nowrap rounded-control bg-teal px-3.5 text-[13px] font-semibold text-white transition-colors hover:bg-teal-dark focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-teal disabled:cursor-not-allowed disabled:opacity-45",
  /** Only for somebody who needs help now. */
  btnUrgent:
    "inline-flex h-10 items-center justify-center gap-1.5 whitespace-nowrap rounded-control bg-danger px-3.5 text-[13px] font-semibold text-white transition-colors hover:bg-danger/85 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-danger disabled:cursor-not-allowed disabled:opacity-45",
  btnSecondary:
    "inline-flex h-8 items-center justify-center gap-1.5 whitespace-nowrap rounded-lg border border-line bg-white px-2.5 text-xs font-semibold text-ink transition-colors hover:bg-canvas focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-teal disabled:cursor-not-allowed disabled:opacity-45",
  btnDanger:
    "inline-flex h-8 items-center justify-center gap-1.5 whitespace-nowrap rounded-lg border border-danger/30 bg-white px-2.5 text-xs font-semibold text-danger transition-colors hover:bg-danger-light focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-danger disabled:cursor-not-allowed disabled:opacity-45",
  iconBtn:
    "inline-flex size-7 items-center justify-center rounded-md text-muted transition-colors hover:bg-canvas hover:text-ink focus-visible:outline-2 focus-visible:outline-teal disabled:cursor-not-allowed disabled:opacity-30",
  card: "rounded-card border border-line bg-white",
  sectionTitle: "text-sm font-semibold text-ink",
};

export function Card({ children, className = "" }: { children: ReactNode; className?: string }) {
  return <section className={`${cls.card} ${className}`}>{children}</section>;
}

const STATUS_STYLE: Record<RouteStatus, string> = {
  ACTIVE: "bg-success-light text-success",
  DRAFT: "bg-canvas text-muted",
  PAUSED: "bg-amber-light text-amber-dark",
  RETIRED: "bg-danger-light text-danger",
};

export function StatusBadge({ status }: { status: RouteStatus }) {
  return (
    <span className={`inline-flex shrink-0 items-center gap-1 rounded-lg px-2 py-1 text-[11px] leading-none font-semibold ${STATUS_STYLE[status]}`}>
      <span className="size-1.5 rounded-full bg-current" aria-hidden />
      {STATUS_LABEL[status]}
    </span>
  );
}

export function DirectionBadge({ direction }: { direction: DirectionType }) {
  return (
    <span className="inline-flex shrink-0 items-center rounded-lg bg-teal-bg px-2 py-1 text-[11px] leading-none font-semibold text-teal-dark">
      {DIRECTION_LABEL[direction]}
    </span>
  );
}

const CODE_STYLE: Record<RouteStatus, string> = {
  ACTIVE: "bg-teal text-white",
  PAUSED: "bg-amber text-ink",
  DRAFT: "bg-muted text-white",
  RETIRED: "bg-line text-muted",
};

export function RouteCode({ code, status }: { code: string; status: RouteStatus }) {
  return (
    <span className={`inline-flex shrink-0 items-center rounded-md px-1.5 py-1 text-[11px] leading-none font-bold ${CODE_STYLE[status]}`}>
      {code}
    </span>
  );
}

export function ErrorState({ message, action }: { message: string; action?: ReactNode }) {
  return (
    <div role="alert" className="flex flex-col items-center gap-3 px-6 py-10 text-center">
      <span className="flex size-10 items-center justify-center rounded-full bg-danger-light text-danger">
        <AlertCircle size={20} aria-hidden />
      </span>
      <p className="max-w-sm text-sm text-ink">{message}</p>
      {action}
    </div>
  );
}

export function EmptyState({ message, action, icon }: { message: string; action?: ReactNode; icon?: ReactNode }) {
  return (
    <div className="flex flex-col items-center gap-3 px-6 py-10 text-center">
      <span className="flex size-10 items-center justify-center rounded-full bg-teal-bg text-teal">{icon ?? <Inbox size={20} aria-hidden />}</span>
      <p className="max-w-sm text-sm text-muted">{message}</p>
      {action}
    </div>
  );
}

export function Banner({ tone, children }: { tone: "danger" | "warning" | "success" | "info"; children: ReactNode }) {
  const style = {
    danger: "bg-danger-light text-danger",
    warning: "bg-amber-light text-amber-dark",
    success: "bg-success-light text-success",
    info: "bg-teal-bg text-teal-dark",
  }[tone];
  return (
    <div role={tone === "danger" ? "alert" : "status"} className={`flex items-start gap-2.5 rounded-control px-3 py-2.5 text-[13px] font-medium ${style}`}>
      {children}
    </div>
  );
}

export function Skeleton({ className = "" }: { className?: string }) {
  return <div className={`animate-pulse rounded-control bg-canvas ${className}`} aria-hidden />;
}
