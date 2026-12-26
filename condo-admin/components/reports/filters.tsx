import { Download } from "lucide-react";
import Form from "next/form";

import { Field } from "@/components/routes/field";
import { cls } from "@/components/ui";
import type { Community } from "@/lib/api-types";
import { REPORT_TIMES } from "@/lib/api-types-m7d";
import { filterQuery, type ReportFilters } from "@/lib/reports";
import { categoryLabel, t, VEHICLE_CATEGORIES } from "@/lib/strings";

const f = t.reports.filters;

/** What the report counts; it stays in the address, so a link shows the same report. */
export function ReportFilterBar({ filters, communities, today, valid }: { filters: ReportFilters; communities: Community[] | null; today: string; valid: boolean }) {
  const query = filterQuery(filters);
  return (
    <Form key={query} action="/reports" scroll={false} className="flex flex-wrap items-end gap-2.5">
      <Field id="report-from" label={f.from}>
        <input id="report-from" name="from" type="date" required max={today} defaultValue={filters.from} className={`${cls.input} w-36`} />
      </Field>
      <Field id="report-to" label={f.to}>
        <input id="report-to" name="to" type="date" required max={today} defaultValue={filters.to} className={`${cls.input} w-36`} />
      </Field>
      {communities ? <Choice id="report-community" name="communityId" label={f.community} value={filters.communityId ?? ""} options={[["", f.all], ...communities.map((c): [string, string] => [c.id, c.nameEn])]} /> : null}
      <Choice id="report-vehicle" name="vehicleCategory" label={f.vehicle} value={filters.vehicleCategory ?? ""} options={[["", f.all], ...VEHICLE_CATEGORIES.map((c): [string, string] => [c, categoryLabel(c)])]} />
      <Choice id="report-time" name="time" label={f.time} value={filters.time} options={REPORT_TIMES.map((time) => [time, f.times[time]])} />
      <button type="submit" className={cls.btnPrimary}>
        {f.show}
      </button>
      {valid ? (
        <a href={`/reports/by-route?${query}`} className={`${cls.btnSecondary} h-10 rounded-control px-3.5 text-[13px]`}>
          <Download size={15} aria-hidden />
          {f.download}
        </a>
      ) : null}
    </Form>
  );
}

function Choice({ id, name, label, value, options }: { id: string; name: string; label: string; value: string; options: [string, string][] }) {
  return (
    <Field id={id} label={label}>
      <select id={id} name={name} defaultValue={value} className={`${cls.input} max-w-50 min-w-32 pr-8`}>
        {options.map(([v, text]) => (
          <option key={v} value={v}>
            {text}
          </option>
        ))}
      </select>
    </Field>
  );
}
