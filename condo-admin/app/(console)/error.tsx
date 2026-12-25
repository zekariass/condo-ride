"use client";

import { Card, cls, ErrorState } from "@/components/ui";
import { t } from "@/lib/strings";

/** Unexpected errors inside the console. Backend problems are shown inline; this catches the rest. */
export default function ConsoleError({ error, retry }: { error: unknown; retry: () => void }) {
  const digest = error instanceof Error && "digest" in error ? String((error as Error & { digest?: string }).digest ?? "") : "";
  return (
    <Card>
      <ErrorState
        message={digest ? `${t.errors.unexpected} Reference ${digest}.` : t.errors.unexpected}
        action={
          <button type="button" onClick={() => retry()} className={cls.btnSecondary}>
            {t.common.retry}
          </button>
        }
      />
    </Card>
  );
}
