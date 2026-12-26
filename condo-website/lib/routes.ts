/** What `GET /public/v1/routes` answers (API specification §2.7, schema `PublicRoute`). */
export interface PublicRoute {
  code: string;
  nameEn: string;
  nameAm: string;
  direction: "OUTBOUND" | "RETURN" | "OTHER";
  minutes: number;
  fareFrom?: { amountMinor: number; currency: string } | null;
  stops: { nameEn: string; nameAm: string }[];
}

export const GROUPS = ["OUTBOUND", "RETURN", "OTHER"] as const;

/** Routes by direction, in the order of the page, without empty groups. */
export function byDirection(routes: PublicRoute[]): [PublicRoute["direction"], PublicRoute[]][] {
  return GROUPS.map((direction): [PublicRoute["direction"], PublicRoute[]] => [direction, routes.filter((route) => route.direction === direction)]).filter(
    ([, list]) => list.length > 0,
  );
}

/** For the start page: from home into the city first, and no more than `most`. */
export const highlights = (routes: PublicRoute[], most = 4): PublicRoute[] =>
  byDirection(routes)
    .flatMap(([, list]) => list)
    .slice(0, most);

/** Whole birr without decimals: 4500 santim are "45", 4550 are "45.50". */
export function birr(santim: number): string {
  const whole = Math.trunc(santim / 100).toLocaleString("en-US");
  const rest = santim % 100;
  return rest === 0 ? whole : `${whole}.${String(rest).padStart(2, "0")}`;
}
