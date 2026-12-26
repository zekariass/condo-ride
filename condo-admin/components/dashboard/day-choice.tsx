"use client";

import { StatusTabs } from "@/components/verification/list-parts";
import { t } from "@/lib/strings";

const h = t.dashboard.hours;

/** Which day the chart shows; it stays in the URL. */
export const DayChoice = ({ tomorrow }: { tomorrow: boolean }) => (
  <StatusTabs
    label={h.day}
    current={tomorrow ? "tomorrow" : "today"}
    href={(value) => (value === "tomorrow" ? "/?day=tomorrow" : "/")}
    tabs={[
      { value: "today", label: h.today },
      { value: "tomorrow", label: h.tomorrow },
    ]}
  />
);
