"use client";

import { MessageCircleQuestion } from "lucide-react";
import Link from "next/link";
import { useRouter } from "next/navigation";

import { cell, Table, TwoLines } from "@/components/payments/parts";
import { Card, EmptyState } from "@/components/ui";
import { LoadMore, SearchBox, StatusTabs, usePaged } from "@/components/verification/list-parts";
import { supportCasesAction } from "@/lib/actions/support";
import type { SupportDesk, SupportItem, SupportPage, SupportQuery, SupportStatus } from "@/lib/api-types-m7";
import { formatAddisDateTime } from "@/lib/format";
import { ago } from "@/lib/safety";
import { t } from "@/lib/strings";
import { supportHref, waited } from "@/lib/support";

import { nameOf, StatusPill, TeamPill } from "./parts";

const s = t.support;
const STATUSES: SupportStatus[] = ["OPEN", "ANSWERED", "CLOSED"];

/** A11 (Figma 102:324). A search looks through all of them, so the tabs are then not lit. */
export function SupportList({ filters, desks, waiting, page, now }: { filters: SupportQuery; desks: SupportDesk[]; waiting?: number; page: SupportPage; now: string }) {
  const router = useRouter();
  const { status, desk, mine, query } = filters;
  const { items, hasMore, loadMore, loading, error } = usePaged<SupportItem>(page, (cursor) => supportCasesAction(filters, cursor));
  const searching = !!query;
  return (
    <div className="flex flex-col gap-4">
      <div className="flex flex-wrap items-center gap-3">
        <StatusTabs
          label={s.title}
          current={searching ? "" : status}
          href={(value) => supportHref({ status: value, desk, mine })}
          tabs={STATUSES.map((value) => ({ value, label: s.tab[value], count: value === "OPEN" ? waiting : undefined }))}
        />
        <div className="ml-auto flex flex-wrap items-center justify-end gap-3">
          {searching ? null : (
            <label className="flex items-center gap-2 text-xs font-semibold">
              <input type="checkbox" checked={!!mine} onChange={(e) => router.replace(supportHref({ status, desk, mine: e.target.checked }), { scroll: false })} className="size-4 accent-teal" />
              {s.mine}
            </label>
          )}
          {searching || desks.length < 2 ? null : (
            <StatusTabs
              label={s.teams}
              current={desk ?? ""}
              href={(value) => supportHref({ status, desk: value, mine })}
              tabs={[{ value: "", label: s.team.all }, ...desks.map((value) => ({ value, label: s.team[value] }))]}
            />
          )}
          <SearchBox id="support-query" label={s.search} value={query ?? ""} params={{}} />
        </div>
      </div>
      <Card className="overflow-hidden">
        {items.length === 0 ? (
          <EmptyState icon={<MessageCircleQuestion size={20} aria-hidden />} message={searching ? s.emptySearch : s.empty[status]} />
        ) : (
          <Table head={[searching ? s.col.found : s.col[status], s.col.about, s.col.who, s.col.takenBy, s.col.team]}>
            {items.map((item) => (
              <Row key={item.id} item={item} now={now} searching={searching} />
            ))}
          </Table>
        )}
        {items.length && !searching ? <LoadMore shown={s.showing(items.length)} label={t.drivers.loadMore} hasMore={hasMore} loading={loading} error={error} onMore={loadMore} /> : null}
      </Card>
    </div>
  );
}

function Row({ item, now, searching }: { item: SupportItem; now: string; searching: boolean }) {
  return (
    <tr className="relative border-t border-line first:border-0 hover:bg-canvas/50">
      <td className={`${cell} whitespace-nowrap`}>
        <span className="flex flex-col items-start gap-1">
          {searching ? <StatusPill status={item.status} /> : null}
          <When item={item} now={now} />
        </span>
      </td>
      <td className={cell}>
        {/* The link covers the row. */}
        <Link href={`/support/${item.id}`} className="after:absolute after:inset-0 hover:text-teal-dark focus-visible:outline-none focus-visible:after:outline-2 focus-visible:after:-outline-offset-2 focus-visible:after:outline-teal">
          <TwoLines top={s.topic[item.topic]} sub={item.code} />
        </Link>
      </td>
      <td className={cell}>
        <TwoLines top={nameOf(item)} sub={t.safety.role[item.reporterRole]} />
      </td>
      <td className={cell}>{item.assignedTo ? <span className="font-semibold">{item.assignedTo}</span> : <span className="text-muted">{s.nobody}</span>}</td>
      <td className={cell}>
        <TeamPill desk={item.desk} />
      </td>
    </tr>
  );
}

function When({ item: { waitingSince, closedAt, lastMessageAt, outcome }, now }: { item: SupportItem; now: string }) {
  if (waitingSince) return <TwoLines top={waited(waitingSince, now)} sub={s.since(formatAddisDateTime(waitingSince))} />;
  if (closedAt) return <TwoLines top={formatAddisDateTime(closedAt)} sub={outcome ? s.outcome[outcome] : undefined} />;
  return <TwoLines top={ago(lastMessageAt, now)} sub={formatAddisDateTime(lastMessageAt)} />;
}
