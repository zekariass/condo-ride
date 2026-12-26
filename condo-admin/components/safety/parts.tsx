import { Pill } from "@/components/verification/badges";
import type { IncidentItem } from "@/lib/api-types-m7";
import { t } from "@/lib/strings";

const TONE = { OPEN: "danger", IN_PROGRESS: "warning", CLOSED: "muted" } as const;

export function IncidentPill({ status }: { status: IncidentItem["status"] }) {
  return (
    <Pill tone={TONE[status]} dot={status !== "CLOSED"}>
      {t.safety.status[status]}
    </Pill>
  );
}

export const nameOf = (item: IncidentItem) => item.reporterName || t.safety.noName;
export const vehicleOf = ({ vehicle }: IncidentItem["ride"]) => `${vehicle.make} ${vehicle.model}`;
