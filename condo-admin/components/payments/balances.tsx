"use client";

import Link from "next/link";

import { Card, cls, EmptyState, ErrorState } from "@/components/ui";
import { LoadMore, SearchBox, StatusTabs, usePaged } from "@/components/verification/list-parts";
import { listPositionsAction } from "@/lib/actions/payments";
import { POSITION_FILTERS, type CashPosition, type Page, type PositionFilter } from "@/lib/api-types-m4";
import { formatAddisDate } from "@/lib/format";
import { formatBirr } from "@/lib/money";
import { t } from "@/lib/strings";

import { CashPill, cell, SectionTitle, Table, TwoLines } from "./parts";

const l = t.payments.list;

type Row = CashPosition & { id: string };
const rows = (page: Page<CashPosition>): Page<Row> => ({ ...page, items: page.items.map((x) => ({ ...x, id: x.driver.id })) });

/** A08 · Driver balances (Figma 83:77). Filter and search live in the URL. */
export function Balances({ filter, query, initial, error }: { filter: PositionFilter; query: string; initial: Page<Row> | null; error: string | null }) {
  const { items, hasMore, loadMore, loading, error: moreError } = usePaged<Row>(initial, async (cursor) => {
    const res = await listPositionsAction(filter, query, cursor);
    return res.ok ? { ok: true, data: rows(res.data) } : res;
  });
  const href = (value: string) => {
    const qs = new URLSearchParams({ status: value });
    if (query) qs.set("query", query);
    return `/payments?${qs}`;
  };
  return (
    <Card className="flex flex-col gap-3 p-4.5">
      <SectionTitle title={l.title} body={l.subtitle} />
      <div className="flex flex-wrap items-center gap-2">
        <div className="w-70 max-w-full">
          <SearchBox id="position-query" label={l.search} value={query} params={{ status: filter }} />
        </div>
        <StatusTabs label={l.filterLabel} current={filter} href={href} tabs={POSITION_FILTERS.map((value) => ({ value, label: l.filters[value] }))} />
      </div>
      {error ? (
        <ErrorState message={error} />
      ) : items.length === 0 ? (
        <EmptyState message={query ? l.emptySearch : l.empty[filter]} />
      ) : (
        <Table head={Object.values(l.col)} hiddenLast>
          {items.map((x) => {
            return (
              <tr key={x.id} className="border-t border-line">
                <th scope="row" className={`${cell} font-normal`}>
                  <TwoLines top={x.driver.name} sub={<span className="whitespace-nowrap">{x.driver.phoneMasked}</span>} />
                </th>
                <td className={`${cell} whitespace-nowrap tabular-nums`}>
                  <TwoLines top={formatBirr(x.outstanding.amountMinor)} sub={l.of(formatBirr(x.maxOutstanding.amountMinor))} />
                </td>
                <td className={`${cell} whitespace-nowrap tabular-nums`}>
                  <TwoLines strong={false} top={l.ofTrips(x.unsettledRides, x.maxRides)} sub={x.ownLimits ? l.ownLimits : null} />
                </td>
                <td className={`${cell} whitespace-nowrap`}>{x.oldestOwedSince ? formatAddisDate(x.oldestOwedSince) : "—"}</td>
                <td className={`${cell} whitespace-nowrap tabular-nums`}>{formatBirr(x.prepaid.amountMinor)}</td>
                <td className={cell}>
                  <CashPill position={x} />
                </td>
                <td className={`${cell} text-right`}>
                  <Link href={`/payments/drivers/${encodeURIComponent(x.id)}`} className={cls.btnSecondary} aria-label={`${l.open}: ${x.driver.name}`}>
                    {l.open}
                  </Link>
                </td>
              </tr>
            );
          })}
        </Table>
      )}
      {!error && items.length ? <LoadMore shown={l.showing(items.length)} label={t.drivers.loadMore} hasMore={hasMore} loading={loading} error={moreError} onMore={loadMore} /> : null}
    </Card>
  );
}
