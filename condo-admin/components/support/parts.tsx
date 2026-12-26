import { Pill } from "@/components/verification/badges";
import type { SupportDesk, SupportItem, SupportStatus } from "@/lib/api-types-m7";
import { t } from "@/lib/strings";

const TONE = { OPEN: "warning", ANSWERED: "success", CLOSED: "muted" } as const;

export const StatusPill = ({ status }: { status: SupportStatus }) => (
  <Pill tone={TONE[status]} dot={false}>
    {t.support.status[status]}
  </Pill>
);

export const TeamPill = ({ desk }: { desk: SupportDesk }) => (
  <Pill tone={desk === "SAFETY" ? "danger" : "info"} dot={false}>
    {t.support.team[desk]}
  </Pill>
);

export const nameOf = (item: SupportItem) => item.reporterName || t.safety.noName;
