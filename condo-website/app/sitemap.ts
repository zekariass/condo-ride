import type { MetadataRoute } from "next";

import { languagePath } from "@/lib/content";
import { isDraft, type LegalName } from "@/lib/legal/versions";
import { LANGUAGES, PAGES, SITE } from "@/lib/site";

const listed = PAGES.filter((page) => !((page === "/terms" || page === "/privacy") && isDraft(page.slice(1) as LegalName)));

export default function sitemap(): MetadataRoute.Sitemap {
  return listed.flatMap((page) =>
    LANGUAGES.map((language) => ({
      url: SITE.url + languagePath(language, page),
      alternates: { languages: Object.fromEntries(LANGUAGES.map((one) => [one, SITE.url + languagePath(one, page)])) },
    })),
  );
}
