import { cell, SectionTitle, StatCard, Table, TwoLines } from "@/components/payments/parts";
import { Card, EmptyState } from "@/components/ui";
import type { ReportFigures, RouteReport as Report } from "@/lib/api-types-m7d";
import { formatDay } from "@/lib/format";
import { formatBirr } from "@/lib/money";
import { dayCount, growth } from "@/lib/reports";
import { DIRECTION_LABEL, t } from "@/lib/strings";

import { Bars, Numbers } from "./bars";

const r = t.reports;
const NONE = "–";

const count = new Intl.NumberFormat("en-US");
export const number = (n: number): string => count.format(n);
export const percent = (n: number | null | undefined): string => (n == null ? NONE : `${n}%`);
/** A report is about whole birr; the file has the santim. */
export const wholeBirr = (minor: number): string => formatBirr(Math.round(minor / 100) * 100);

/** A13 · Trips, seats, demand and money by route and direction (Figma 109:77). */
export function RouteReport({ report }: { report: Report }) {
  return (
    <>
      <Cards report={report} />
      <div className="grid grid-cols-1 items-start gap-4 xl:grid-cols-[3fr_2fr]">
        <Days report={report} />
        <ThereAndBack report={report} />
      </div>
      <Routes report={report} />
    </>
  );
}

function Cards({ report: { total, before, from, to } }: { report: Report }) {
  const c = r.cards;
  const days = dayCount(from, to);
  const change = growth(total.passengers, before.passengers);
  return (
    <div className="grid grid-cols-2 gap-3 lg:grid-cols-3 xl:grid-cols-5">
      <StatCard label={c.trips} value={number(total.tripsCompleted)} sub={c.calledOff(total.tripsCalledOff)} />
      <StatCard label={c.passengers} value={number(total.passengers)} sub={change === null ? c.noneBefore(days) : c.change(change, days)} />
      <StatCard label={c.fill} value={percent(total.seatFillPercent)} sub={c.fillSub} />
      <StatCard label={c.fares} value={wholeBirr(total.fares.amountMinor)} sub={total.averageFare ? c.average(wholeBirr(total.averageFare.amountMinor)) : c.noFares} />
      <StatCard label={c.earnings} value={wholeBirr(total.driverEarnings.amountMinor)} sub={c.earningsSub} />
    </div>
  );
}

/** "1 Dec": the year is above. */
const short = (day: string) => formatDay(day).replace(/ \d{4}$/, "");

function Days({ report: { days } }: { report: Report }) {
  const d = r.days;
  const middle = Math.floor((days.length - 1) / 2);
  const ticks = days.length < 8 ? days.map((_, i) => i) : [0, middle, days.length - 1];
  return (
    <Card className="flex flex-col gap-4 p-4.5">
      <SectionTitle title={d.title} />
      {days.some((x) => x.passengers) ? (
        <>
          <Bars height={130} bars={days.map((x, i) => ({ key: x.date, low: x.passengers, tick: ticks.includes(i) ? short(x.date) : undefined, title: formatDay(x.date), lines: [d.passengers(x.passengers), d.trips(x.trips)] }))} />
          <Numbers label={r.numbers} head={Object.values(d.col)} rows={days.map((x) => [formatDay(x.date), x.passengers, x.trips])} />
        </>
      ) : (
        <EmptyState message={d.empty} />
      )}
    </Card>
  );
}

function ThereAndBack({ report: { directions } }: { report: Report }) {
  const d = r.directions;
  const rows: [string, (f: ReportFigures) => string][] = [
    [d.passengers, (f) => number(f.passengers)],
    [d.fill, (f) => percent(f.seatFillPercent)],
    [d.free, (f) => number(f.seatsFree)],
    [d.looking, (f) => (f.peopleLooking == null ? NONE : number(f.peopleLooking))],
    [d.onTime, (f) => percent(f.onTimePercent)],
  ];
  return (
    <Card className="flex flex-col gap-3 p-4.5">
      <SectionTitle title={d.title} />
      <table className="w-full text-left text-[13px]">
        <thead className="text-xs text-muted">
          <tr>
            <td />
            {directions.map((x) => (
              <th key={x.direction} scope="col" className="py-1.5 pl-3 font-medium">
                {DIRECTION_LABEL[x.direction]}
              </th>
            ))}
          </tr>
        </thead>
        <tbody>
          {rows.map(([label, of]) => (
            <tr key={label}>
              <th scope="row" className="py-1.5 font-normal text-muted">
                {label}
              </th>
              {directions.map((x) => (
                <td key={x.direction} className="py-1.5 pl-3 font-semibold tabular-nums">
                  {of(x.figures)}
                </td>
              ))}
            </tr>
          ))}
        </tbody>
      </table>
    </Card>
  );
}

function Routes({ report: { routes } }: { report: Report }) {
  const b = r.table;
  if (!routes.length)
    return (
      <Card>
        <EmptyState message={b.empty} />
      </Card>
    );
  const numbers = `${cell} tabular-nums`;
  return (
    <Card className="flex flex-col gap-3 p-4.5">
      <SectionTitle title={b.label} body={b.note} />
      <Table head={Object.values(b.col)}>
        {routes.map(({ routeId, code, nameEn, direction, figures: f }) => (
          <tr key={routeId} className="border-t border-line">
            <th scope="row" className={`${cell} min-w-45 font-normal`}>
              <TwoLines top={`${code} · ${nameEn}`} sub={DIRECTION_LABEL[direction]} />
            </th>
            <td className={numbers}>
              <TwoLines top={number(f.trips)} sub={f.joinedOnTheWay ? b.joined(f.joinedOnTheWay) : null} />
            </td>
            <td className={numbers}>
              <TwoLines top={number(f.passengers)} sub={f.noShows ? b.absent(f.noShows) : null} />
            </td>
            <td className={numbers}>{percent(f.seatFillPercent)}</td>
            <td className={numbers}>{number(f.seatsFree)}</td>
            <td className={`${numbers} whitespace-nowrap`}>{f.averageFare ? wholeBirr(f.averageFare.amountMinor) : NONE}</td>
            <td className={`${numbers} whitespace-nowrap`}>{wholeBirr(f.driverEarnings.amountMinor)}</td>
            <td className={numbers}>
              <TwoLines top={number(f.tripsCalledOff)} sub={f.bookingsCancelled ? b.bookings(f.bookingsCancelled) : null} />
            </td>
            <td className={numbers}>
              {f.peopleLooking == null ? <span className="text-muted">{b.unknown}</span> : <TwoLines top={b.people(f.peopleLooking)} sub={f.peopleFoundNone ? b.foundNone(f.peopleFoundNone) : null} />}
            </td>
          </tr>
        ))}
      </Table>
    </Card>
  );
}
