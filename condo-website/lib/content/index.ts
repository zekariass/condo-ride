import type { Metadata } from "next";

import { isDraft, type LegalName } from "@/lib/legal/versions";
import type { Language } from "@/lib/shared-trip";
import { LANGUAGES, type PagePath } from "@/lib/site";

import { am } from "./am";
import { en, type Content } from "./en";

export type { Content };

export const CONTENT: Record<Language, Content> = { en, am };

export const languagePath = (language: Language, page: PagePath) => `/${language}${page}`;

/** Title, description and the address of the same page in the other language. */
export function pageMetadata(language: Language, page: PagePath, title?: string, description?: string): Metadata {
  const legal = page === "/terms" || page === "/privacy" ? (page.slice(1) as LegalName) : null;
  return {
    ...(title ? { title } : {}),
    ...(description ? { description } : {}),
    alternates: {
      canonical: languagePath(language, page),
      languages: { ...Object.fromEntries(LANGUAGES.map((one) => [one, languagePath(one, page)])), "x-default": languagePath("en", page) },
    },
    ...(legal && isDraft(legal) ? { robots: { index: false, follow: true } } : {}),
  };
}
