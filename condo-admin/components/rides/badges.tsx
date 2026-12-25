import { AlertTriangle } from "lucide-react";

import { Pill } from "@/components/verification/badges";
import type { RideAttention, RideStatus } from "@/lib/api-types-m3c";
import { ATTENTION_LABEL, RIDE_STATUS_LABEL } from "@/lib/strings";

const STATUS_TONE: Record<RideStatus, React.ComponentProps<typeof Pill>["tone"]> = {
  DRAFT: "muted",
  PUBLISHED: "info",
  READY_TO_DEPART: "warning",
  IN_PROGRESS: "success",
  COMPLETED: "muted",
  CANCELLED: "danger",
  NOT_OPERATED: "danger",
};

export function RideStatusBadge({ status }: { status: RideStatus }) {
  return <Pill tone={STATUS_TONE[status]}>{RIDE_STATUS_LABEL[status]}</Pill>;
}

export function AttentionBadge({ attention }: { attention: RideAttention }) {
  return (
    <Pill tone={attention === "OVERDUE" ? "danger" : "warning"} dot={false}>
      <AlertTriangle size={11} aria-hidden />
      {ATTENTION_LABEL[attention]}
    </Pill>
  );
}
