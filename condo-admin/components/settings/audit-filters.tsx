import Form from "next/form";
import Link from "next/link";
import type { ReactNode } from "react";

import { Field } from "@/components/routes/field";
import { cls } from "@/components/ui";
import type { StaffMember } from "@/lib/api-types-m2";
import { AUDIT_FAMILIES, auditQuery, type AuditFilters } from "@/lib/settings";
import { t } from "@/lib/strings";

const f = t.auditLog.filter;

/** What is shown; it stays in the address, so a link shows the same entries. */
export function AuditFilterBar({ filters, staff, today }: { filters: AuditFilters; staff: StaffMember[] | null; today: string }) {
  return (
    <Form action="/settings/audit-log" scroll={false} className="flex flex-wrap items-end gap-2.5">
      <Choice id="audit-action" name="action" label={f.action} value={filters.action}>
        <option value="">{f.all}</option>
        {AUDIT_FAMILIES.map((family) => (
          <option key={family} value={family}>
            {t.auditLog.family[family]}
          </option>
        ))}
      </Choice>
      {staff ? (
        <Choice id="audit-who" name="actorId" label={f.who} value={filters.actorId}>
          <option value="">{f.everybody}</option>
          {staff.map((member) => (
            <option key={member.id} value={member.id}>
              {member.fullName}
            </option>
          ))}
        </Choice>
      ) : null}
      <Field id="audit-from" label={f.from}>
        <input id="audit-from" name="from" type="date" max={today} defaultValue={filters.from} className={`${cls.input} w-36`} />
      </Field>
      <Field id="audit-to" label={f.to}>
        <input id="audit-to" name="to" type="date" max={today} defaultValue={filters.to} className={`${cls.input} w-36`} />
      </Field>
      <Field id="audit-about" label={f.about} className="min-w-50 flex-1">
        <input id="audit-about" name="targetId" maxLength={64} autoComplete="off" defaultValue={filters.targetId} className={cls.input} />
      </Field>
      <button type="submit" className={cls.btnPrimary}>
        {f.show}
      </button>
      {auditQuery(filters) ? (
        <Link href="/settings/audit-log" scroll={false} className={`${cls.btnSecondary} h-10 text-[13px]`}>
          {f.clear}
        </Link>
      ) : null}
    </Form>
  );
}

function Choice({ id, name, label, value, children }: { id: string; name: string; label: string; value?: string; children: ReactNode }) {
  return (
    <Field id={id} label={label}>
      <select id={id} name={name} defaultValue={value ?? ""} className={`${cls.input} max-w-55 min-w-40 pr-8`}>
        {children}
      </select>
    </Field>
  );
}
