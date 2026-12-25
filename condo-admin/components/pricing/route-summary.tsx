import Link from "next/link";

import { cls } from "@/components/ui";
import { Pill } from "@/components/verification/badges";
import { getMe, getNow, listFareTables, previewFares } from "@/lib/admin-api";
import { attempt } from "@/lib/api";
import { CATEGORY_CODES } from "@/lib/api-types-m3a";
import { formatBirr } from "@/lib/money";
import { inEffectAt, isOpen, newestFirst } from "@/lib/pricing";
import { can } from "@/lib/roles";
import { categoryLabel, t } from "@/lib/strings";

import { PhaseBadge } from "./parts";

const p = t.pricing;

/** Pricing block of the A03 settings column: the full-route fare charged now per category, and any open change. */
export async function RoutePricingSummary({ routeId, hasStops }: { routeId: string; hasStops: boolean }) {
  const me = await getMe();
  if (!can(me.roles, "pricing.read")) return <p className="text-xs text-muted">{p.noAccessBody}</p>;
  if (!hasStops) return <p className="text-xs text-muted">{p.fares.noVersion}</p>;
  const [tables, ...previews] = await Promise.all([
    attempt(() => listFareTables({ routeId })),
    ...CATEGORY_CODES.map((categoryCode) => attempt(() => previewFares({ routeId, categoryCode }))),
  ]);
  if (tables.error) return <p className="text-xs text-danger">{tables.error.friendly}</p>;
  const now = await getNow();
  return (
    <>
      <p className="text-xs text-muted">{p.fares.summaryFull}</p>
      <ul className="flex flex-col divide-y divide-line rounded-control border border-line">
        {CATEGORY_CODES.map((code, i) => {
          const own = tables.data.filter((x) => x.categoryCode === code);
          const live = inEffectAt(own, now);
          const open = newestFirst(own).find(isOpen);
          const full = previews[i].data?.fullRoute.farePerSeat.amountMinor;
          return (
            <li key={code}>
              <Link href={`/routes/${encodeURIComponent(routeId)}/pricing?category=${code}`} className="flex items-center gap-2 px-3 py-2.5 hover:bg-canvas">
                <span className="flex min-w-0 flex-1 flex-col">
                  <span className="text-[13px] font-semibold">{categoryLabel(code)}</span>
                  <span className="text-[11px] text-muted">{live ? p.routes.live(live.version) : p.routes.none}</span>
                </span>
                {open ? <PhaseBadge rule={open} now={now} /> : null}
                {full === undefined ? <Pill tone="warning">{p.fares.noPreview}</Pill> : <span className="text-sm font-semibold tabular-nums">{formatBirr(full)}</span>}
              </Link>
            </li>
          );
        })}
      </ul>
      <div>
        <Link href={`/routes/${encodeURIComponent(routeId)}/pricing`} className={cls.btnSecondary}>
          {p.fares.open}
        </Link>
      </div>
    </>
  );
}
