import { MousePointerClick } from "lucide-react";
import type { Metadata } from "next";

import { Card, EmptyState } from "@/components/ui";
import { t } from "@/lib/strings";

export const metadata: Metadata = { title: "Routes & stops" };

/** /routes with nothing selected yet. */
export default function RoutesIndexPage() {
  return (
    <Card>
      <EmptyState icon={<MousePointerClick size={20} aria-hidden />} message={t.routes.selectPrompt} />
    </Card>
  );
}
