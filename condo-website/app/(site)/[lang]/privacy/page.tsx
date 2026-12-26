import type { Metadata } from "next";

import { LegalPage } from "@/components/legal-page";
import { CONTENT, pageMetadata } from "@/lib/content";
import { pageLanguage } from "@/lib/language";

export async function generateMetadata(): Promise<Metadata> {
  const language = await pageLanguage();
  return pageMetadata(language, "/privacy", CONTENT[language].footer.privacy);
}

export default async function PrivacyPage() {
  return <LegalPage name="privacy" language={await pageLanguage()} />;
}
