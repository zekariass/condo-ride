import { CardGrid, cell, SectionTitle, StatCard, Table, TwoLines } from "@/components/payments/parts";
import { Card, EmptyState } from "@/components/ui";
import { Pill } from "@/components/verification/badges";
import type { PeakDemandReport, PeakDemandRow } from "@/lib/api-types-m5";
import { formatAddisTime } from "@/lib/format";
import { t } from "@/lib/strings";

import { DayTabs } from "./demand-tabs";
import { RouteName } from "./parts";

const b = t.demand.board;

const booked = (offered: number, free: number) => (offered ? `${Math.round(((offered - free) / offered) * 100)} %` : "–");

/** A09 · People waiting and seats in the peak hours of a day (Figma 94:177). */
export function Board({ report: r, days }: { report: PeakDemandReport; days: { value: string; label: string }[] }) {
  return (
    <>
      <CardGrid>
        <StatCard label={b.waiting} value={b.people(r.peopleWaiting)} sub={b.waitingSub} tone={r.peopleWaiting ? "warning" : "plain"} />
        <StatCard label={b.free} value={String(r.seatsFree)} sub={b.onTrips(r.trips)} />
        <StatCard label={b.short} value={String(r.shortWindows)} sub={b.shortSub} tone={r.shortWindows ? "danger" : "plain"} />
        <StatCard label={b.booked} value={booked(r.seatsOffered, r.seatsFree)} sub={b.ofOffered(r.seatsOffered)} />
      </CardGrid>
      <Card className="flex flex-col gap-3 p-4.5">
        <div className="flex flex-wrap items-start justify-between gap-3">
          <SectionTitle title={b.title} body={b.subtitle} />
          <DayTabs days={days} current={r.date} />
        </div>
        {r.items.length === 0 ? (
          <EmptyState message={b.empty} />
        ) : (
          <Table head={Object.values(b.col)}>
            {r.items.map((x) => (
              <tr key={`${x.route.id} ${x.start}`} className="border-t border-line">
                <th scope="row" className={`${cell} font-normal`}>
                  <RouteName route={x.route} />
                </th>
                <td className={`${cell} whitespace-nowrap tabular-nums`}>{`${formatAddisTime(x.start)}–${formatAddisTime(x.end)}`}</td>
                <td className={`${cell} whitespace-nowrap tabular-nums`}>
                  <TwoLines top={b.people(x.peopleWaiting)} sub={b.wanted(x.seatsWanted)} />
                </td>
                <td className={`${cell} tabular-nums`}>{x.trips}</td>
                <td className={`${cell} whitespace-nowrap tabular-nums`}>
                  <TwoLines top={x.seatsFree} sub={x.trips ? b.of(x.seatsOffered) : b.noTrips} />
                </td>
                <td className={`${cell} whitespace-nowrap tabular-nums`}>{booked(x.seatsOffered, x.seatsFree)}</td>
                <td className={cell}>
                  <Balance row={x} />
                </td>
              </tr>
            ))}
          </Table>
        )}
      </Card>
    </>
  );
}

/** Red from as many missing seats as a car has. */
function Balance({ row }: { row: PeakDemandRow }) {
  if (!row.trips && row.peopleWaiting) return <Pill tone="danger" dot={false}>{b.nobodyDrives}</Pill>;
  if (row.seatsShort) return <Pill tone={row.seatsShort >= 4 ? "danger" : "warning"} dot={false}>{b.seatsShort(row.seatsShort)}</Pill>;
  return row.trips ? <Pill tone="success" dot={false}>{b.enough}</Pill> : <Pill tone="muted" dot={false}>{b.quiet}</Pill>;
}
