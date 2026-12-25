import "server-only";

/** Base URL of condo-backend-api, read on the server only. */
export const API_URL = (process.env.CONDO_API_URL ?? "http://localhost:8095").replace(/\/+$/, "");

/**
 * Dev-only in-memory backend (`CONDO_API_MOCK=1 npm run dev`). `NODE_ENV` is inlined at build time, so a
 * production build (`next build` / `next start`) can never turn it on, whatever the environment says.
 */
export const MOCK_API = process.env.NODE_ENV !== "production" && process.env.CONDO_API_MOCK === "1";

export const SECURE_COOKIES = process.env.NODE_ENV === "production";
