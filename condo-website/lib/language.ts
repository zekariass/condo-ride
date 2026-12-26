import { notFound } from "next/navigation";
import { lang } from "next/root-params";

import type { Language } from "./shared-trip";
import { isLanguage } from "./site";

/** The language in the address, or `null`: then the page does not exist. */
export async function addressLanguage(): Promise<Language | null> {
  const language = await lang();
  return language && isLanguage(language) ? language : null;
}

/** For pages. Not for the layout: what stands in for a missing page is shown inside it. */
export const pageLanguage = async (): Promise<Language> => (await addressLanguage()) ?? notFound();
