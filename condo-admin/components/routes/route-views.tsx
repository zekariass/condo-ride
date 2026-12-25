import Link from "next/link";

import { t } from "@/lib/strings";

const f = t.pricing.fares;

/** Switch between a route's stops and settings (A03) and its prices (A03b). */
export function RouteViews({ routeId, current }: { routeId: string; current: "stops" | "pricing" }) {
  const base = `/routes/${encodeURIComponent(routeId)}`;
  return (
    <nav aria-label={f.viewLabel} className="flex rounded-control bg-canvas p-1">
      {(
        [
          ["stops", base, f.stopsTab],
          ["pricing", `${base}/pricing`, f.pricingTab],
        ] as const
      ).map(([key, href, label]) => (
        <Link
          key={key}
          href={href}
          scroll={false}
          aria-current={key === current ? "page" : undefined}
          className={`rounded-lg px-3 py-1.5 text-xs font-semibold transition-colors focus-visible:outline-2 focus-visible:outline-teal ${key === current ? "bg-white text-ink shadow-sm" : "text-muted hover:text-ink"}`}
        >
          {label}
        </Link>
      ))}
    </nav>
  );
}
