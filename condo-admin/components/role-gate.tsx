import { Lock } from "lucide-react";

import { Card } from "@/components/ui";

/** Whole-page state when the signed-in person's roles don't cover the screen. The API would answer 403 anyway. */
export function NoAccess({ title, body }: { title: string; body: string }) {
  return (
    <Card>
      <div className="flex flex-col items-center gap-3 px-6 py-14 text-center">
        <span className="flex size-12 items-center justify-center rounded-full bg-canvas text-muted">
          <Lock size={22} aria-hidden />
        </span>
        <p className="text-base font-semibold">{title}</p>
        <p className="max-w-md text-sm text-muted">{body}</p>
      </div>
    </Card>
  );
}

/** Grey lock banner under controls that are visible but disabled for this person's role. */
export function RoleNote({ title, body }: { title: string; body?: string }) {
  return (
    <div role="note" className="flex items-start gap-2.5 rounded-control border border-line bg-canvas px-3 py-2.5 text-[13px] text-ink">
      <Lock size={16} className="mt-0.5 shrink-0 text-muted" aria-hidden />
      <span className="flex flex-col gap-0.5">
        <span className="font-semibold">{title}</span>
        {body ? <span className="text-muted">{body}</span> : null}
      </span>
    </div>
  );
}
