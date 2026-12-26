"use client";

import { ChevronDown } from "lucide-react";
import { Fragment, useCallback, useState } from "react";

import { cell, Table, TwoLines } from "@/components/payments/parts";
import { Card, EmptyState } from "@/components/ui";
import { LoadMore, usePaged } from "@/components/verification/list-parts";
import { auditLogAction } from "@/lib/actions/settings";
import type { AuditEntry, AuditPage } from "@/lib/api-types-m7f";
import type { StaffRoleName } from "@/lib/api-types-m2";
import { formatAddisDate, formatAddisSeconds } from "@/lib/format";
import { ROLE_LABEL } from "@/lib/roles";
import { codeInWords, jsonLines, type AuditFilters } from "@/lib/settings";
import { t } from "@/lib/strings";

const a = t.auditLog;

function who(entry: AuditEntry): string {
  if (entry.actorType === "SYSTEM") return a.system;
  if (entry.actorType === "USER") return a.user;
  return entry.actor?.name || a.formerStaff;
}

/** A14a · The entries, newest first; one opens in place with what was before and after (Figma 113:386). */
export function AuditTable({ log, filters }: { log: AuditPage; filters: AuditFilters }) {
  const more = useCallback((cursor: string) => auditLogAction(filters, cursor), [filters]);
  const { items, hasMore, loadMore, loading, error } = usePaged<AuditEntry>(log, more);
  const [open, setOpen] = useState<string | null>(null);
  if (!items.length)
    return (
      <Card>
        <EmptyState message={a.empty} />
      </Card>
    );
  return (
    <Card className="overflow-hidden">
      <Table head={Object.values(a.col)} flush>
        {items.map((entry) => {
          const isOpen = open === entry.id;
          const what = codeInWords(entry.action);
          const day = formatAddisDate(entry.at);
          const time = formatAddisSeconds(entry.at);
          return (
            <Fragment key={entry.id}>
              <tr className="border-t border-line align-top">
                <th scope="row" className={`${cell} font-normal whitespace-nowrap`}>
                  <button
                    type="button"
                    aria-expanded={isOpen}
                    aria-label={a.open(what, `${day}, ${time}`)}
                    onClick={() => setOpen(isOpen ? null : entry.id)}
                    className="flex items-start gap-2 text-left hover:text-teal-dark focus-visible:outline-2 focus-visible:outline-teal"
                  >
                    <ChevronDown size={16} className={`mt-0.5 shrink-0 text-muted transition-transform ${isOpen ? "" : "-rotate-90"}`} aria-hidden />
                    <TwoLines top={day} sub={time} />
                  </button>
                </th>
                <td className={cell}>
                  <TwoLines top={who(entry)} sub={entry.actorRole ? (ROLE_LABEL[entry.actorRole as StaffRoleName] ?? codeInWords(entry.actorRole)) : null} />
                </td>
                <td className={cell}>
                  <TwoLines top={what} sub={entry.action} />
                </td>
                <td className={cell}>
                  <TwoLines
                    top={entry.targetType ? codeInWords(entry.targetType) : "—"}
                    sub={entry.targetId ? <span title={entry.targetId}>{entry.targetId.length > 22 ? `${entry.targetId.slice(0, 18)}…` : entry.targetId}</span> : null}
                  />
                </td>
                <td className={`${cell} max-w-70 break-words`}>{entry.reason ?? "—"}</td>
              </tr>
              {isOpen ? (
                <tr className="border-t border-line bg-canvas/40">
                  <td colSpan={5} className="px-4 py-4">
                    <Details entry={entry} />
                  </td>
                </tr>
              ) : null}
            </Fragment>
          );
        })}
      </Table>
      <LoadMore shown={a.showing(items.length)} label={a.more} hasMore={hasMore} loading={loading} error={error} onMore={loadMore} />
    </Card>
  );
}

function Details({ entry }: { entry: AuditEntry }) {
  const before = jsonLines(entry.before);
  const after = jsonLines(entry.after);
  const origin = [
    entry.targetId ? `${a.id} ${entry.targetId}` : null,
    entry.ip ? `${a.ip} ${entry.ip}` : null,
    entry.correlationId ? `${a.request} ${entry.correlationId}` : null,
  ].filter(Boolean);
  return (
    <div className="flex flex-col gap-3">
      {before.length || after.length ? (
        <div className="grid grid-cols-1 gap-3 lg:grid-cols-2">
          <Lines title={a.before} lines={before} other={after} />
          <Lines title={a.after} lines={after} other={before} />
        </div>
      ) : (
        <p className="text-[13px] text-muted">{a.nothing}</p>
      )}
      <p className="text-xs break-all text-muted">{origin.join(" · ")}</p>
    </div>
  );
}

/** Lines that the other side does not have are bold: they are what changed. */
function Lines({ title, lines, other }: { title: string; lines: [string, string][]; other: [string, string][] }) {
  const same = new Set(other.map((line) => line.join("\n")));
  return (
    <div className="flex min-w-0 flex-col gap-1.5 rounded-control border border-line bg-white px-3.5 py-3">
      <span className="text-xs font-medium text-muted">{title}</span>
      {lines.length ? (
        <ul className="text-[13px] break-words">
          {lines.map(([path, text]) => (
            <li key={path} className={other.length && !same.has(`${path}\n${text}`) ? "font-semibold" : ""}>
              {path ? `${path}: ` : ""}
              {text}
            </li>
          ))}
        </ul>
      ) : (
        <span className="text-[13px] text-muted">—</span>
      )}
    </div>
  );
}
