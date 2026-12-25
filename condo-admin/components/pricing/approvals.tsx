import Link from "next/link";

import { Card, cls, EmptyState } from "@/components/ui";
import type { RuleBase } from "@/lib/api-types-m3a";
import { isOwn } from "@/lib/pricing";
import type { PricingAccess } from "@/lib/roles";
import { t } from "@/lib/strings";

import { PhaseBadge } from "./parts";
import { whenText } from "./text";

const a = t.pricing.approvals;

export type Change = { rule: RuleBase; name: string; href: string };

/** A07 · Submitted changes first, then drafts (Figma 72:77). Decisions are made after opening the comparison. */
export function Approvals({ changes, now, access }: { changes: Change[]; now: number; access: PricingAccess }) {
  const oldestFirst = changes.toSorted((x, y) => x.rule.createdAt.localeCompare(y.rule.createdAt));
  return (
    <div className="flex flex-col gap-4">
      <List title={a.waitingTitle} body={a.waitingBody} empty={a.waitingEmpty} by={a.submittedBy} items={oldestFirst.filter((c) => c.rule.status === "PENDING_APPROVAL")} now={now} access={access} />
      <List title={a.draftsTitle} body={a.draftsBody} empty={a.draftsEmpty} by={a.createdBy} items={oldestFirst.filter((c) => c.rule.status === "DRAFT")} now={now} access={access} />
    </div>
  );
}

function List({ title, body, empty, by, items, now, access }: { title: string; body: string; empty: string; by: string; items: Change[]; now: number; access: PricingAccess }) {
  return (
    <Card className="flex flex-col gap-3 p-5">
      <div className="flex flex-col gap-0.5">
        <h2 className="text-base font-bold">{title}</h2>
        <p className="text-xs text-muted">{body}</p>
      </div>
      {items.length ? (
        <div className="overflow-x-auto rounded-control border border-line">
          <table className="w-full text-left text-[13px]">
            <thead className="bg-canvas text-xs text-muted">
              <tr>
                {[a.change, a.appliesFrom, by, a.status, a.action].map((h) => (
                  <th key={h} scope="col" className="px-3.5 py-2.5 font-medium">
                    {h}
                  </th>
                ))}
              </tr>
            </thead>
            <tbody>
              {items.map(({ rule, name, href }) => {
                const pending = rule.status === "PENDING_APPROVAL";
                const actorId = pending ? rule.submittedById : rule.createdById;
                const actor = pending ? rule.submittedByName : rule.createdByName;
                const mayDecide = pending && access.approve && !isOwn(rule, access.staffId);
                return (
                  <tr key={rule.id} className="border-t border-line">
                    <th scope="row" className="px-3.5 py-2.5 font-semibold">
                      {name}
                      <span className="block text-xs font-normal text-muted">{t.pricing.version(rule.version)}</span>
                    </th>
                    <td className="px-3.5 py-2.5">{whenText(rule, now)}</td>
                    <td className="px-3.5 py-2.5">{actorId === access.staffId ? t.pricing.you : (actor ?? "—")}</td>
                    <td className="px-3.5 py-2.5">
                      <PhaseBadge rule={rule} now={now} />
                    </td>
                    <td className="px-3.5 py-2.5">
                      <Link href={href} className={cls.btnSecondary} aria-label={`${mayDecide ? a.review : a.open}: ${name}`}>
                        {mayDecide ? a.review : !pending && access.edit ? a.edit : a.open}
                      </Link>
                      {pending && access.approve && !mayDecide ? <span className="mt-1 block text-[11px] text-muted">{a.own}</span> : null}
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      ) : (
        <EmptyState message={empty} />
      )}
    </Card>
  );
}
