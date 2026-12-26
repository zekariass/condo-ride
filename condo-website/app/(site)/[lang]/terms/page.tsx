import type { Metadata } from "next";

import { LegalPage } from "@/components/legal-page";
import { CONTENT, pageMetadata } from "@/lib/content";
import { pageLanguage } from "@/lib/language";

export async function generateMetadata(): Promise<Metadata> {
  const language = await pageLanguage();
  return pageMetadata(language, "/terms", CONTENT[language].footer.terms);
}

export default async function TermsPage() {
  return <LegalPage name="terms" language={await pageLanguage()} />;
}
