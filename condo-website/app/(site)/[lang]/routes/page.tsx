import type { Metadata } from "next";
import { Suspense } from "react";

import { RouteList } from "@/components/routes";
import { PageTop } from "@/components/section";
import { CONTENT, pageMetadata } from "@/lib/content";
import { pageLanguage } from "@/lib/language";

export async function generateMetadata(): Promise<Metadata> {
  const language = await pageLanguage();
  const m = CONTENT[language].routes;
  return pageMetadata(language, "/routes", m.title, m.intro);
}

/** W03 All routes (Figma 111:112). */
export default async function RoutesPage() {
  const language = await pageLanguage();
  const m = CONTENT[language].routes;
  return (
    <>
      <PageTop label={m.label} title={m.title} intro={m.intro} />
      <div className="mx-auto flex w-full max-w-6xl flex-col gap-10 px-6 py-14">
        <Suspense fallback={<p className="text-muted">{m.loading}</p>}>
          <RouteList language={language} />
        </Suspense>
      </div>
    </>
  );
}
