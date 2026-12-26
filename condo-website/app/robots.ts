import type { MetadataRoute } from "next";

import { SITE } from "@/lib/site";

/** Trip links and the way back from a payment say "noindex" themselves; a page that may not be read cannot say it. */
export default function robots(): MetadataRoute.Robots {
  return { rules: { userAgent: "*", allow: "/" }, sitemap: `${SITE.url}/sitemap.xml` };
}
