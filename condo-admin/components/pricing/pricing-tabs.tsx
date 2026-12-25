"use client";

import { StatusTabs, type Tab } from "@/components/verification/list-parts";
import { t } from "@/lib/strings";

const href = (value: string) => `/pricing?tab=${value}`;

/** The /pricing tabs. A client component because `StatusTabs` takes a function, which a page cannot pass to it. */
export const PricingTabs = ({ tabs, current }: { tabs: Tab[]; current: string }) => <StatusTabs label={t.pricing.tabs.label} tabs={tabs} current={current} href={href} />;
