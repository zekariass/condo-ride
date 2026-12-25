"use client";

import { useState, useTransition } from "react";

import { Card } from "@/components/ui";
import { ActionButton } from "@/components/verification/action-button";
import { problemText } from "@/components/verification/action-dialog";
import { Pill } from "@/components/verification/badges";
import { runChecksAction } from "@/lib/actions/payments";
import type { FinanceChecks } from "@/lib/api-types-m4";
import { formatAddisDateTime } from "@/lib/format";
import type { PaymentAccess } from "@/lib/roles";
import { CHECK_LABEL, codeText, t } from "@/lib/strings";

import { cell, ErrorBanner, SectionTitle, Table } from "./parts";

const c = t.payments.checks;

/** A08d · The nightly comparison of the books with trips and payments (Figma 83:1276). */
export function Checks({ checks, access }: { checks: FinanceChecks; access: PaymentAccess }) {
  const [error, setError] = useState<string | null>(null);
  const [running, start] = useTransition();
  const last = checks.lastRun;
  const findings = last?.findings ?? [];
  const open = findings.some((x) => x.repaired < x.count);
  const run = () => {
    setError(null);
    start(async () => {
      const res = await runChecksAction();
      if (!res.ok) setError(problemText(res));
    });
  };
  return (
    <Card className="flex flex-col items-start gap-4 p-4.5">
      <SectionTitle title={c.title} body={c.body} />
      <div role="status" className="flex flex-wrap items-center gap-2.5 text-[13px] text-muted">
        {last ? (
          <>
            <Pill tone={last.ok ? "success" : open ? "danger" : "warning"} dot={false}>
              {last.ok ? c.ok : c.problems(findings.length)}
            </Pill>
            {c.lastRun(formatAddisDateTime(last.at))}
          </>
        ) : (
          c.never
        )}
      </div>
      {findings.length ? (
        <div className="w-full max-w-2xl">
          <Table head={Object.values(c.col)}>
            {findings.map((x) => (
              <tr key={x.check} className="border-t border-line">
                <th scope="row" className={`${cell} font-semibold`}>
                  {CHECK_LABEL[x.check] ?? codeText(x.check)}
                </th>
                <td className={`${cell} tabular-nums`}>{x.count}</td>
                <td className={cell}>
                  <Pill tone={x.repaired >= x.count ? "success" : "danger"} dot={false}>
                    {x.repaired >= x.count ? c.repaired : x.repaired ? c.partly(x.repaired, x.count) : c.open}
                  </Pill>
                </td>
              </tr>
            ))}
          </Table>
        </div>
      ) : null}
      {open ? <ErrorBanner>{c.openBody}</ErrorBanner> : null}
      {error ? <ErrorBanner>{error}</ErrorBanner> : null}
      <ActionButton icon={null} label={running ? c.running : c.run} allowed={access.runChecks && !running} needs={access.runChecks ? c.running : access.needsRunChecks} onClick={run} />
    </Card>
  );
}
