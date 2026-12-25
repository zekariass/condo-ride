import type { Metadata } from "next";
import Link from "next/link";
import { Suspense } from "react";

import { DriverAccount } from "@/components/payments/driver-account";
import { PaymentsSkeleton } from "@/components/payments/shell";
import { NoAccess } from "@/components/role-gate";
import { Card, cls, ErrorState } from "@/components/ui";
import { getMe, getNow, getPosition, listLiabilities, listTransactions } from "@/lib/admin-api";
import { attempt } from "@/lib/api";
import { paymentAccess } from "@/lib/roles";
import { t } from "@/lib/strings";

export const metadata: Metadata = { title: "Driver balance" };

/** A08a · One driver's commission account (Figma 83:414). */
export default function DriverBalancePage({ params, searchParams }: PageProps<"/payments/drivers/[id]">) {
  return (
    <Suspense fallback={<PaymentsSkeleton />}>
      <Account params={params} searchParams={searchParams} />
    </Suspense>
  );
}

async function Account({ params, searchParams }: PageProps<"/payments/drivers/[id]">) {
  const [{ id }, sp, me] = await Promise.all([params, searchParams, getMe()]);
  const access = paymentAccess(me.roles);
  if (!access.read) return <NoAccess title={t.payments.noAccessTitle} body={t.payments.noAccessBody} />;
  const filter = sp.trips === "closed" ? "CLOSED" : "OPEN";
  const [position, trips, transactions] = await Promise.all([
    attempt(() => getPosition(id)),
    attempt(() => listLiabilities(id, filter, undefined, 25)),
    attempt(() => listTransactions(id, undefined, 25)),
  ]);
  if (position.error) {
    return (
      <Card>
        <ErrorState
          message={position.error.code === "NOT_FOUND" ? t.payments.driver.notFound : position.error.friendly}
          action={
            <Link href="/payments" className={cls.btnSecondary}>
              {t.payments.driver.back}
            </Link>
          }
        />
      </Card>
    );
  }
  // Keyed by driver so dialogs never carry over from one driver to the next.
  return (
    <DriverAccount
      key={position.data.driver.id}
      position={position.data}
      filter={filter}
      trips={{ page: trips.data, error: trips.error?.friendly ?? null }}
      transactions={{ page: transactions.data, error: transactions.error?.friendly ?? null }}
      now={await getNow()}
      access={access}
    />
  );
}
