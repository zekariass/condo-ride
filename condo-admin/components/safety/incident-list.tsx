"use client";

import { ShieldCheck } from "lucide-react";
import Link from "next/link";

import { cell, Table, TwoLines } from "@/components/payments/parts";
import { Card, cls, EmptyState } from "@/components/ui";
import { LoadMore, StatusTabs, usePaged } from "@/components/verification/list-parts";
import { closedIncidentsAction } from "@/lib/actions/safety";
import type { IncidentItem, IncidentPage } from "@/lib/api-types-m7";
import { formatAddisDateTime, formatAddisTime } from "@/lib/format";
import { ago } from "@/lib/safety";
import { t } from "@/lib/strings";

import { IncidentPill, nameOf, vehicleOf } from "./parts";

const s = t.safety;

/** A10 (Figma 100:77). Open ones are never more than a page; closed ones can be. */
export function IncidentList({ closed, page, now }: { closed: boolean; page: IncidentPage; now: string }) {
  const paged = usePaged<IncidentItem>(page, (cursor) => closedIncidentsAction(cursor));
  const items = closed ? paged.items : page.items;
  return (
    <div className="flex flex-col gap-4">
      <StatusTabs
        label={s.title}
        current={closed ? "closed" : "open"}
        href={(value) => (value === "closed" ? "/safety?closed=1" : "/safety")}
        tabs={[
          { value: "open", label: s.openTab },
          { value: "closed", label: s.closedTab },
        ]}
      />
      <Card className="overflow-hidden">
        {items.length === 0 ? (
          <EmptyState icon={<ShieldCheck size={20} aria-hidden />} message={closed ? s.emptyClosed : s.empty} />
        ) : (
          <Table head={[s.col.called, s.col.who, s.col.ride, s.col.status, s.openOne]} hiddenLast>
            {items.map((item) => (
              <Row key={item.id} item={item} now={now} />
            ))}
          </Table>
        )}
        {closed && items.length ? <LoadMore shown={s.showing(items.length)} label={t.drivers.loadMore} hasMore={paged.hasMore} loading={paged.loading} error={paged.error} onMore={paged.loadMore} /> : null}
      </Card>
    </div>
  );
}

function Row({ item, now }: { item: IncidentItem; now: string }) {
  const { ride } = item;
  const waiting = item.status === "OPEN";
  const notes = [item.handledBy, item.outcome ? s.outcome[item.outcome] : item.safeAt ? s.saysSafe : null].filter(Boolean).join(" · ");
  return (
    <tr className="border-t border-line first:border-0">
      <td className={`${cell} whitespace-nowrap`}>
        <TwoLines top={item.closedAt ? formatAddisDateTime(item.raisedAt) : formatAddisTime(item.raisedAt)} sub={ago(item.raisedAt, now)} />
      </td>
      <td className={cell}>
        <TwoLines top={nameOf(item)} sub={s.role[item.reporterRole]} />
      </td>
      <td className={cell}>
        <TwoLines top={`${ride.route.code} · ${ride.route.nameEn}`} sub={`${vehicleOf(ride)} · ${ride.vehicle.plate}`} />
      </td>
      <td className={cell}>
        <span className="flex flex-col items-start gap-1">
          <IncidentPill status={item.status} />
          {notes ? <span className="text-xs text-muted">{notes}</span> : null}
        </span>
      </td>
      <td className={`${cell} text-right`}>
        <Link href={`/safety/${item.id}`} aria-label={s.openLabel(nameOf(item))} className={waiting ? cls.btnUrgent : `${cls.btnSecondary} h-10 text-[13px]`}>
          {s.openOne}
        </Link>
      </td>
    </tr>
  );
}
