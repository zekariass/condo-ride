import type { Metadata } from "next";

import "../globals.css";
import { bodyClass, htmlClass } from "@/lib/fonts";
import { SITE } from "@/lib/site";

export const metadata: Metadata = {
  metadataBase: new URL(SITE.url),
  title: { default: "Condo Ride", template: "%s · Condo Ride" },
  robots: { index: false, follow: false },
};

/** Pages somebody reaches by a link and not by looking around: no header, no footer, language chosen in the page. */
export default function AloneLayout({ children }: { children: React.ReactNode }) {
  return (
    <html lang="en" className={htmlClass}>
      <body className={bodyClass}>{children}</body>
    </html>
  );
}
