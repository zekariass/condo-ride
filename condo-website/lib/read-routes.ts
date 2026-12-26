import { cacheLife } from "next/cache";
import { connection } from "next/server";

import type { PublicRoute } from "./routes";
import { SITE } from "./site";

async function cachedRoutes(): Promise<PublicRoute[]> {
  "use cache";
  cacheLife({ stale: 300, revalidate: 300, expire: 86_400 });
  const response = await fetch(`${SITE.apiUrl}/public/v1/routes`, { signal: AbortSignal.timeout(5_000) });
  // A thrown error is not kept: the next visitor asks again.
  if (!response.ok) throw new Error(`Routes: status ${response.status}`);
  return (await response.json()) as PublicRoute[];
}

/** The routes, at most five minutes old; `null` when the API does not answer. Never asked while building. */
export async function readRoutes(): Promise<PublicRoute[] | null> {
  await connection();
  try {
    return await cachedRoutes();
  } catch {
    return null;
  }
}
