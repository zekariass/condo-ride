"use client";

import { StatusTabs } from "@/components/verification/list-parts";
import { REPORT_PATHS, type ReportTab } from "@/lib/reports";
import { t } from "@/lib/strings";

const r = t.reports.tabs;

/** The A13 tabs. A client component because `StatusTabs` takes a function, which a page cannot pass to it. */
export const ReportTabs = ({ tabs, current }: { tabs: ReportTab[]; current: ReportTab }) => (
  <StatusTabs label={r.label} current={current} href={(value) => REPORT_PATHS[value as ReportTab]} tabs={tabs.map((value) => ({ value, label: r[value] }))} />
);
