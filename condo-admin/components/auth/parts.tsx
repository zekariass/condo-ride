import { Skeleton } from "@/components/ui";
import { MOCK_API } from "@/lib/config";
import { MOCK_SIGN_IN_HINT } from "@/lib/mock/hint";

export function AuthHeading({ title, subtitle }: { title: string; subtitle: string }) {
  return (
    <header className="mb-5 flex flex-col gap-1.5">
      <h1 className="text-[22px] font-bold tracking-tight">{title}</h1>
      <p className="text-[13px] text-muted">{subtitle}</p>
    </header>
  );
}

export function FormSkeleton({ rows }: { rows: number }) {
  return (
    <div className="flex flex-col gap-5" aria-busy="true">
      {Array.from({ length: rows }, (_, i) => (
        <Skeleton key={i} className="h-16" />
      ))}
      <Skeleton className="h-11" />
    </div>
  );
}

/** Dev-only: how to sign in against the mock backend. */
export function MockHint() {
  // NODE_ENV inline so production builds drop the branch (and the dev hint text) entirely.
  if (process.env.NODE_ENV === "production" || !MOCK_API) return null;
  return <p className="mb-5 rounded-control border border-dashed border-amber bg-amber-light px-3 py-2 text-xs text-amber-dark">{MOCK_SIGN_IN_HINT}</p>;
}
