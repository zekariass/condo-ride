import { AlertCircle } from "lucide-react";
import type { ReactNode } from "react";

import { Banner, Card, cls } from "@/components/ui";
import { Pill } from "@/components/verification/badges";
import type { CashPosition } from "@/lib/api-types-m4";
import { formatAddisDayMonth } from "@/lib/format";
import { CASH_STATE_LABEL, t } from "@/lib/strings";

import { CASH_TONE } from "./text";

const VALUE_TONE = { danger: "text-danger", warning: "text-amber-dark", info: "text-teal-dark", success: "text-success", plain: "text-ink" };

export function StatCard({ label, value, sub, tone = "plain" }: { label: string; value: string; sub: ReactNode; tone?: keyof typeof VALUE_TONE }) {
  return (
    <Card className="flex min-w-0 flex-col gap-1 px-4.5 py-4">
      <span className="text-xs text-muted">{label}</span>
      <span className={`text-[22px] leading-tight font-bold tabular-nums ${VALUE_TONE[tone]}`}>{value}</span>
      <span className="text-xs text-muted">{sub}</span>
    </Card>
  );
}

export const CardGrid = ({ children }: { children: ReactNode }) => <div className="grid grid-cols-2 gap-3 xl:grid-cols-4">{children}</div>;

export function SectionTitle({ title, body }: { title: string; body?: string }) {
  return (
    <div className="flex flex-col gap-0.5">
      <h2 className="text-sm font-bold">{title}</h2>
      {body ? <p className="text-xs text-muted">{body}</p> : null}
    </div>
  );
}

/** The bordered table of the A08 frames. `head` is the first row; the last column is usually the action. */
export function Table({ head, children, hiddenLast, flush }: { head: string[]; children: ReactNode; /** The last heading is only for screen readers. */ hiddenLast?: boolean; /** Fills a card, which has the border. */ flush?: boolean }) {
  return (
    <div className={`relative overflow-x-auto ${flush ? "" : "rounded-control border border-line"}`}>
      <table className="w-full text-left text-[13px]">
        <thead className="bg-canvas/60 text-xs text-muted">
          <tr>
            {head.map((h, i) => (
              <th key={h} scope="col" className="px-4 py-2.5 font-medium whitespace-nowrap">
                {hiddenLast && i === head.length - 1 ? <span className="sr-only">{h}</span> : h}
              </th>
            ))}
          </tr>
        </thead>
        <tbody>{children}</tbody>
      </table>
    </div>
  );
}

export const cell = "px-4 py-3";

export function TwoLines({ top, sub, strong = true }: { top: ReactNode; sub?: ReactNode; strong?: boolean }) {
  return (
    <span className="flex flex-col">
      <span className={strong ? "font-semibold" : ""}>{top}</span>
      {sub ? <span className="text-xs font-normal text-muted">{sub}</span> : null}
    </span>
  );
}

export function CashPill({ position }: { position: Pick<CashPosition, "state" | "overrideUntil"> }) {
  const { state, overrideUntil } = position;
  return (
    <Pill tone={CASH_TONE[state]} dot={false}>
      {state === "OVERRIDE" && overrideUntil ? t.payments.state.allowedUntil(formatAddisDayMonth(overrideUntil)) : CASH_STATE_LABEL[state]}
    </Pill>
  );
}

/** Label on the left, value on the right, as in the review dialog (84:137). */
export function Facts({ rows }: { rows: [string, ReactNode][] }) {
  return (
    <dl className="flex flex-col gap-2.5 text-[13px]">
      {rows.map(([label, value]) => (
        <div key={label} className="flex items-start justify-between gap-6">
          <dt className="shrink-0 text-muted">{label}</dt>
          <dd className="min-w-0 text-right font-semibold break-words">{value}</dd>
        </div>
      ))}
    </dl>
  );
}

export function ErrorBanner({ children }: { children: ReactNode }) {
  return (
    <Banner tone="danger">
      <AlertCircle size={18} className="mt-px shrink-0" aria-hidden />
      <span>{children}</span>
    </Banner>
  );
}

export const wideSecondary = `${cls.btnSecondary} h-10 text-[13px]`;
