"use client";

import { useEffect, useRef, useState } from "react";

import { liveRidesAction } from "@/lib/actions/rides";
import type { LiveRides } from "@/lib/api-types-m3c";

const REFRESH_MS = 15_000;

/**
 * Keeps the rides fresh while the page can be seen: a request {@link REFRESH_MS} after the previous answer, none in a
 * hidden tab, and one right away when the tab comes back with older data. After a failure the last answer stays.
 */
export function useLiveRides(initial: LiveRides | null) {
  const [shown, setShown] = useState(initial);
  const [rides, setRides] = useState(initial);
  const [failed, setFailed] = useState(initial === null);
  const triedAt = useRef(0);

  if (initial !== shown) {
    setShown(initial);
    if (initial) setRides(initial);
    setFailed(initial === null);
  }

  useEffect(() => {
    let timer: ReturnType<typeof setTimeout> | undefined;
    let asking = false;
    let left = false;

    async function refresh() {
      asking = true;
      // A rejected action means the console itself did not answer; it counts like an API error.
      const answer = await liveRidesAction().catch(() => null);
      asking = false;
      triedAt.current = Date.now();
      if (left) return;
      if (answer?.ok) setRides(answer.data);
      setFailed(!answer?.ok);
      plan();
    }

    function plan() {
      clearTimeout(timer);
      if (asking || document.hidden) return;
      timer = setTimeout(refresh, Math.max(0, triedAt.current + REFRESH_MS - Date.now()));
    }

    if (!triedAt.current) triedAt.current = Date.now();
    plan();
    document.addEventListener("visibilitychange", plan);
    return () => {
      left = true;
      clearTimeout(timer);
      document.removeEventListener("visibilitychange", plan);
    };
  }, []);

  return { rides, failed };
}
