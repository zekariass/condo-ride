import { Clock } from "lucide-react";
import Link from "next/link";
import type { ReactNode } from "react";

import { CONTENT, languagePath } from "@/lib/content";
import { readRoutes } from "@/lib/read-routes";
import { birr, byDirection, highlights, type PublicRoute } from "@/lib/routes";
import { fill, type Language } from "@/lib/shared-trip";

import { Section } from "./section";

const name = (thing: { nameEn: string; nameAm: string }, language: Language) => (language === "am" ? thing.nameAm : thing.nameEn);

function fare(route: PublicRoute, language: Language): string | null {
  const m = CONTENT[language].routes;
  return route.fareFrom ? fill(m.from, { price: fill(m.price, { amount: birr(route.fareFrom.amountMinor) }) }) : null;
}

/** W01 "Where we go": up to four routes. Without routes, or without an answer, the start page does without it. */
export async function RouteHighlights({ language }: { language: Language }) {
  const routes = await readRoutes();
  if (!routes?.length) return null;
  const m = CONTENT[language].routes;
  return (
    <Section
      label={m.label}
      title={m.title}
      tone="teal"
      action={
        <Link href={languagePath(language, "/routes")} className="font-semibold text-teal hover:underline">
          {m.all} →
        </Link>
      }
    >
      <ul className="grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
        {highlights(routes).map((route) => (
          <li key={route.code} className="flex flex-col gap-4 rounded-card bg-white p-5">
            <Code>{route.code}</Code>
            <Ends route={route} language={language} />
            <div className="mt-auto flex flex-wrap items-center justify-between gap-2">
              <span className="flex items-center gap-1.5 text-sm text-muted">
                <Clock aria-hidden className="size-4" />
                {fill(m.minutes, { minutes: String(route.minutes) })}
              </span>
              <span className="font-bold text-teal">{fare(route, language)}</span>
            </div>
          </li>
        ))}
      </ul>
    </Section>
  );
}

/** Holds the place of the highlights, so that nothing below moves when they arrive (links jump to sections below). */
export function RouteHighlightsWaiting({ language }: { language: Language }) {
  const m = CONTENT[language].routes;
  return (
    <Section label={m.label} title={m.title} tone="teal">
      <p className="sr-only">{m.loading}</p>
      <div aria-hidden className="grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
        {[1, 2, 3, 4].map((card) => (
          <div key={card} className="h-39 rounded-card bg-white" />
        ))}
      </div>
    </Section>
  );
}

function Ends({ route, language }: { route: PublicRoute; language: Language }) {
  const first = route.stops[0];
  const last = route.stops[route.stops.length - 1];
  if (!first || !last) return <p className="font-semibold">{name(route, language)}</p>;
  return (
    <ol className="flex flex-col gap-2 font-semibold">
      <li className="flex items-center gap-3">
        <span aria-hidden className="size-3 shrink-0 rounded-full border-3 border-teal" />
        {name(first, language)}
      </li>
      <li className="flex items-center gap-3">
        <span aria-hidden className="size-3 shrink-0 rounded-xs bg-amber" />
        {name(last, language)}
      </li>
    </ol>
  );
}

function Code({ children }: { children: ReactNode }) {
  return <span className="self-start rounded-md bg-teal px-2 py-0.5 text-xs font-semibold text-white">{children}</span>;
}

/** W03: all routes by direction, with their stops. */
export async function RouteList({ language }: { language: Language }) {
  const routes = await readRoutes();
  const m = CONTENT[language].routes;
  if (!routes) return <p role="status" className="rounded-card bg-amber-light p-5 text-amber-dark">{m.failed}</p>;
  if (!routes.length) return <p className="rounded-card bg-canvas p-5">{m.none}</p>;
  const titles = { OUTBOUND: m.outbound, RETURN: m.back, OTHER: m.other };
  return (
    <>
      {byDirection(routes).map(([direction, list]) => (
        <section key={direction} className="flex flex-col gap-4">
          <h2 className="text-2xl font-bold">{titles[direction]}</h2>
          <ul className="flex flex-col gap-3">
            {list.map((route) => (
              <li key={route.code} className="flex flex-col gap-3 rounded-card border border-line p-5 sm:flex-row sm:justify-between sm:gap-6">
                <div className="flex flex-col gap-2">
                  <div className="flex flex-wrap items-center gap-3">
                    <Code>{route.code}</Code>
                    <h3 className="text-lg font-semibold">{name(route, language)}</h3>
                  </div>
                  <ol aria-label={m.stops} className="flex flex-wrap text-muted">
                    {route.stops.map((stop, index) => (
                      <li key={index}>
                        {name(stop, language)}
                        {index < route.stops.length - 1 ? <span aria-hidden className="px-1.5">·</span> : null}
                      </li>
                    ))}
                  </ol>
                </div>
                <div className="flex shrink-0 items-baseline justify-between gap-3 sm:flex-col sm:items-end sm:justify-start sm:gap-1">
                  <span className="text-lg font-bold text-teal">{fare(route, language)}</span>
                  <span className="text-sm text-muted">{fill(m.minutes, { minutes: String(route.minutes) })}</span>
                </div>
              </li>
            ))}
          </ul>
        </section>
      ))}
      {routes.some((route) => route.fareFrom) ? <p className="text-sm text-muted">{m.priceNote}</p> : null}
    </>
  );
}
