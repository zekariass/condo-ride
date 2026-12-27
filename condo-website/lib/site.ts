import type { Language } from "./shared-trip";

/** Languages of the public pages; the first part of their address: `/en/routes`, `/am/routes`. */
export const LANGUAGES = ["en", "am"] as const satisfies readonly Language[];

export const isLanguage = (text: string): text is Language => (LANGUAGES as readonly string[]).includes(text);

/** Public pages below the language. `next.config.ts` sends the same addresses without a language to one. */
export const PAGES = ["", "/routes", "/drive", "/terms", "/privacy", "/delete-account"] as const;
export type PagePath = (typeof PAGES)[number];

const clean = (value: string | undefined) => value?.trim().replace(/\/+$/, "") || null;

/** Everything that differs by environment or is not decided yet. What is missing is left out of the pages. */
export const SITE = {
  url: clean(process.env.NEXT_PUBLIC_SITE_URL) ?? "http://localhost:3101",
  apiUrl: clean(process.env.NEXT_PUBLIC_API_URL) ?? "http://localhost:8095",
  appStoreUrl: clean(process.env.NEXT_PUBLIC_APP_STORE_URL),
  playStoreUrl: clean(process.env.NEXT_PUBLIC_PLAY_STORE_URL),
  contactEmail: clean(process.env.NEXT_PUBLIC_CONTACT_EMAIL),
  contactPhone: clean(process.env.NEXT_PUBLIC_CONTACT_PHONE),
};

export const inStores = Boolean(SITE.appStoreUrl || SITE.playStoreUrl);
