"use client";

import { useEffect, useState } from "react";

/**
 * Seconds left of a RATE_LIMITED lock. `key` identifies the response (the action state object), so a new
 * `retryAfterSeconds` restarts the count.
 */
export function useCountdown(seconds: number | undefined, key: unknown): number {
  const [state, setState] = useState({ key, left: seconds ?? 0 });
  if (state.key !== key) setState({ key, left: seconds ?? 0 });
  const left = state.key === key ? state.left : (seconds ?? 0);

  useEffect(() => {
    if (left <= 0) return;
    const id = setTimeout(() => setState((s) => ({ ...s, left: s.left - 1 })), 1000);
    return () => clearTimeout(id);
  }, [left]);

  return left;
}
