import Link from "next/link";

import { Card, cls, ErrorState } from "@/components/ui";
import type { ApiError } from "@/lib/api";
import { t } from "@/lib/strings";

export function ProgrammeError({ error }: { error: ApiError }) {
  return (
    <Card>
      <ErrorState
        message={error.code === "NOT_FOUND" ? t.rewards.notFound : error.friendly}
        action={
          <Link href="/rewards" className={cls.btnSecondary}>
            {t.rewards.back}
          </Link>
        }
      />
    </Card>
  );
}
