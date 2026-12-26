import { Car, Clock, Ticket, TrendingDown, TrendingUp, Users, Wallet, type LucideIcon } from "lucide-react";

import { number, percent, wholeBirr } from "@/components/reports/route-report";
import { Card, ErrorState } from "@/components/ui";
import { getOverview } from "@/lib/admin-api";
import { attempt } from "@/lib/api";
import type { Overview } from "@/lib/api-types-m7d";
import { growth } from "@/lib/reports";
import { t } from "@/lib/strings";

const k = t.dashboard.kpi;

/** How a number moved: `by` decides the arrow and the colour. */
type Change = { by: number; text: string } | null;

export async function Kpis() {
  const overview = await attempt(getOverview);
  if (!overview.data)
    return (
      <Card>
        <ErrorState message={overview.error.friendly} />
      </Card>
    );
  const { now, before, comparedWith } = overview.data;
  const day = new Date(`${comparedWith}T00:00:00Z`).toLocaleDateString("en-GB", { weekday: "long", timeZone: "UTC" });
  const cards: [string, LucideIcon, string, Change][] = [
    [k.onTheWay, Car, number(now.onTheWay), count(now.onTheWay, before.onTheWay, day)],
    [k.seatsBooked, Ticket, number(now.seatsBooked), share(now.seatsBooked, before.seatsBooked, day)],
    [k.seatFill, Users, percent(now.seatFillPercent), points(now, before, "seatFillPercent", day)],
    [k.onTime, Clock, percent(now.onTimePercent), points(now, before, "onTimePercent", day)],
    [k.fares, Wallet, wholeBirr(now.faresBooked.amountMinor), share(now.faresBooked.amountMinor, before.faresBooked.amountMinor, day)],
  ];
  return (
    <div className="grid grid-cols-2 gap-3 lg:grid-cols-3 xl:grid-cols-5" title={k.hint(day)}>
      {cards.map(([label, Icon, value, change]) => (
        <Card key={label} className="flex min-w-0 flex-col gap-1.5 px-4.5 py-4">
          <span className="flex items-start justify-between gap-2 text-[13px] text-muted">
            <span className="pt-1">{label}</span>
            <span className="flex size-8 shrink-0 items-center justify-center rounded-lg bg-teal-bg text-teal">
              <Icon size={16} aria-hidden />
            </span>
          </span>
          <span className="text-2xl leading-tight font-bold tabular-nums">{value}</span>
          <Trend change={change} />
        </Card>
      ))}
    </div>
  );
}

function Trend({ change }: { change: Change }) {
  if (!change) return <span className="text-xs text-muted">{k.noTrips}</span>;
  if (!change.by) return <span className="text-xs text-muted">{change.text}</span>;
  const Arrow = change.by > 0 ? TrendingUp : TrendingDown;
  return (
    <span className={`inline-flex items-center gap-1.5 text-xs font-semibold ${change.by > 0 ? "text-success" : "text-danger"}`}>
      <Arrow size={14} aria-hidden />
      {change.text}
    </span>
  );
}

const signed = (n: number) => `${n > 0 ? "+" : "−"}${number(Math.abs(n))}`;

function count(now: number, before: number, day: string): Change {
  const by = now - before;
  return { by, text: by ? `${signed(by)} ${k.than(day)}` : k.same(day) };
}

function share(now: number, before: number, day: string): Change {
  const by = growth(now, before);
  if (by === null) return { by: 0, text: k.none(day) };
  return { by, text: by ? `${signed(by)}% ${k.than(day)}` : k.same(day) };
}

function points(now: Overview["now"], before: Overview["before"], of: "seatFillPercent" | "onTimePercent", day: string): Change {
  const [a, b] = [now[of], before[of]];
  if (a == null) return null;
  if (b == null) return { by: 0, text: k.none(day) };
  return { by: a - b, text: a === b ? k.same(day) : `${a > b ? "+" : "−"}${k.points(Math.abs(a - b))} ${k.than(day)}` };
}
