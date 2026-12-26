"use client";

import { StatusTabs } from "@/components/verification/list-parts";
import { t } from "@/lib/strings";

const PATH = { demand: "/peak-hours", alerts: "/peak-hours/alerts", hours: "/peak-hours/hours" };
export type DemandTab = keyof typeof PATH;

const d = t.demand;

/** The A09 tabs. A client component because `StatusTabs` takes a function, which a page cannot pass to it. */
export const DemandTabs = ({ current }: { current: DemandTab }) => (
  <StatusTabs label={d.tabs.label} current={current} href={(value) => PATH[value as DemandTab]} tabs={(["demand", "alerts", "hours"] as const).map((value) => ({ value, label: d.tabs[value] }))} />
);

/** The day of the board; it stays in the URL. */
export const DayTabs = ({ days, current }: { days: { value: string; label: string }[]; current: string }) => (
  <StatusTabs label={d.board.day} current={current} href={(value) => `/peak-hours?date=${value}`} tabs={days} />
);
