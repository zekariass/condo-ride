import type { Metadata } from "next";

import "../../globals.css";
import { SiteFooter } from "@/components/site-footer";
import { SiteHeader } from "@/components/site-header";
import { CONTENT } from "@/lib/content";
import { bodyClass, htmlClass } from "@/lib/fonts";
import { addressLanguage } from "@/lib/language";
import { LANGUAGES, SITE } from "@/lib/site";

export const generateStaticParams = () => LANGUAGES.map((lang) => ({ lang }));

export async function generateMetadata(): Promise<Metadata> {
  const m = CONTENT[(await addressLanguage()) ?? "en"];
  return {
    metadataBase: new URL(SITE.url),
    title: { default: m.title, template: "%s · Condo Ride" },
    description: m.description,
    openGraph: { siteName: "Condo Ride", type: "website" },
  };
}

/** W01 shell: header, page content, footer. Informational only; booking is in the mobile app. */
export default async function SiteLayout({ children }: LayoutProps<"/[lang]">) {
  const language = await addressLanguage();
  if (!language) {
    return (
      <html lang="en" className={htmlClass}>
        <body className={bodyClass}>{children}</body>
      </html>
    );
  }
  return (
    <html lang={language} className={htmlClass}>
      <body className={bodyClass}>
        <a href="#content" className="sr-only focus:not-sr-only focus:absolute focus:z-10 focus:m-2 focus:rounded-control focus:bg-white focus:px-4 focus:py-2">
          {CONTENT[language].skip}
        </a>
        <SiteHeader language={language} />
        <main id="content" className="flex flex-1 flex-col">
          {children}
        </main>
        <SiteFooter language={language} />
      </body>
    </html>
  );
}
