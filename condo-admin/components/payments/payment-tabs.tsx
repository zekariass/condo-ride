"use client";

import { StatusTabs, type Tab } from "@/components/verification/list-parts";
import { t } from "@/lib/strings";

const PATH: Record<string, string> = { balances: "/payments", refunds: "/payments/refunds", approvals: "/payments/approvals", limits: "/payments/limits", checks: "/payments/checks" };

/** The A08 tabs. A client component because `StatusTabs` takes a function, which a page cannot pass to it. */
export const PaymentTabs = ({ tabs, current }: { tabs: Tab[]; current: string }) => <StatusTabs label={t.payments.tabs.label} tabs={tabs} current={current} href={(value) => PATH[value]} />;
