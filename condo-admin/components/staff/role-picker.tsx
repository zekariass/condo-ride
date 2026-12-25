"use client";

import type { StaffRole } from "@/lib/api-types";
import type { StaffRoleName } from "@/lib/api-types-m2";
import { ROLE_DESCRIPTION, ROLE_LABEL, ROLE_ORDER } from "@/lib/roles";
import { cls } from "@/components/ui";
import { t } from "@/lib/strings";

/** One row per role: checked or not, and its scope ("" = all communities, else a community id). */
export type RoleDraft = Record<StaffRoleName, { checked: boolean; scope: string }>;

export function toDraft(roles: readonly StaffRole[]): RoleDraft {
  const draft = Object.fromEntries(ROLE_ORDER.map((r) => [r, { checked: false, scope: "" }])) as RoleDraft;
  for (const r of roles) {
    // A role held for several communities shows its first scope; GLOBAL wins over any community.
    const cur = draft[r.role];
    if (!cur.checked) draft[r.role] = { checked: true, scope: r.scopeType === "COMMUNITY" ? (r.scopeId ?? "") : "" };
    else if (r.scopeType === "GLOBAL") cur.scope = "";
  }
  return draft;
}

export function fromDraft(draft: RoleDraft): StaffRole[] {
  return ROLE_ORDER.filter((r) => draft[r].checked).map((r) =>
    draft[r].scope ? { role: r, scopeType: "COMMUNITY" as const, scopeId: draft[r].scope } : { role: r, scopeType: "GLOBAL" as const },
  );
}

/** A06a roles card body / A06c "Roles (at least one)": checkbox, description and scope per role. */
export function RolePicker({
  value,
  onChange,
  communities,
  disabled,
  idPrefix,
}: {
  value: RoleDraft;
  onChange: (next: RoleDraft) => void;
  communities: { id: string; name: string }[];
  disabled?: boolean;
  idPrefix: string;
}) {
  return (
    <ul className="flex flex-col divide-y divide-line">
      {ROLE_ORDER.map((role) => {
        const row = value[role];
        const id = `${idPrefix}-${role}`;
        return (
          <li key={role} className="flex flex-wrap items-center gap-3 py-2.5">
            <input
              id={id}
              type="checkbox"
              checked={row.checked}
              disabled={disabled}
              onChange={(e) => onChange({ ...value, [role]: { ...row, checked: e.target.checked } })}
              className="size-4 shrink-0 accent-teal"
            />
            <label htmlFor={id} className="flex min-w-0 flex-1 flex-col">
              <span className="text-[13px] font-semibold">{ROLE_LABEL[role]}</span>
              <span className="text-xs text-muted">{ROLE_DESCRIPTION[role]}</span>
            </label>
            <label htmlFor={`${id}-scope`} className="sr-only">
              {ROLE_LABEL[role]}: scope
            </label>
            <select
              id={`${id}-scope`}
              value={row.scope}
              disabled={disabled || !row.checked}
              onChange={(e) => onChange({ ...value, [role]: { ...row, scope: e.target.value } })}
              className={`${cls.input.replace("w-full", "w-44 shrink-0")} h-8 text-xs`}
            >
              <option value="">{t.staffAdmin.allCommunities}</option>
              {communities.map((c) => (
                <option key={c.id} value={c.id}>
                  {c.name}
                </option>
              ))}
            </select>
          </li>
        );
      })}
    </ul>
  );
}
