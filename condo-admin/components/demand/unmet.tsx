import { cell, SectionTitle, Table, TwoLines } from "@/components/payments/parts";
import { Card, EmptyState } from "@/components/ui";
import { Pill } from "@/components/verification/badges";
import type { UnmetDemand } from "@/lib/api-types-m5";
import { formatAddisDate } from "@/lib/format";
import { daysOfBits, daysText } from "@/lib/peak-hours";
import { t } from "@/lib/strings";

import { Way } from "./parts";

const u = t.demand.unmet;

/** A09a · Alerts that no trip suits, and ways that no route goes (Figma 94:543). */
export function Unmet({ unmet }: { unmet: UnmetDemand }) {
  return (
    <>
      <Card className="flex flex-col gap-3 p-4.5">
        <SectionTitle title={u.title} body={u.subtitle} />
        {unmet.alerts.length === 0 ? (
          <EmptyState message={u.empty} />
        ) : (
          <Table head={Object.values(u.col)}>
            {unmet.alerts.map((x) => (
              <tr key={`${x.origin.placeId} ${x.destination.placeId}`} className="border-t border-line">
                <th scope="row" className={`${cell} font-normal`}>
                  <Way origin={x.origin} destination={x.destination} />
                </th>
                <td className={`${cell} tabular-nums`}>{x.people}</td>
                <td className={`${cell} tabular-nums`}>{x.seats}</td>
                <td className={`${cell} whitespace-nowrap`}>{daysText(daysOfBits(x.daysOfWeek))}</td>
                <td className={`${cell} whitespace-nowrap tabular-nums`}>{`${x.windowStart}–${x.windowEnd}`}</td>
                <td className={cell}>
                  {x.routes.length ? (
                    <TwoLines top={x.routes.map((r) => r.code).join(", ")} sub={x.routes.length === 1 ? x.routes[0].nameEn : null} />
                  ) : (
                    <Pill tone="danger" dot={false}>
                      {u.noRoute}
                    </Pill>
                  )}
                </td>
              </tr>
            ))}
          </Table>
        )}
      </Card>
      <Card className="flex flex-col gap-3 p-4.5">
        <SectionTitle title={u.searches.title} body={u.searches.subtitle} />
        {unmet.searches.length === 0 ? (
          <EmptyState message={u.searches.empty} />
        ) : (
          <Table head={Object.values(u.searches.col)}>
            {unmet.searches.map((x) => (
              <tr key={`${x.origin.placeId} ${x.destination.placeId}`} className="border-t border-line">
                <th scope="row" className={`${cell} font-normal`}>
                  <Way origin={x.origin} destination={x.destination} />
                </th>
                <td className={`${cell} tabular-nums`}>{x.people}</td>
                <td className={`${cell} whitespace-nowrap`}>{formatAddisDate(x.lastSearchedAt)}</td>
              </tr>
            ))}
          </Table>
        )}
      </Card>
    </>
  );
}
