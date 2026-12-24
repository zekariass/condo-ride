import { navItem } from "./nav";

/** Placeholder for a console section that a later milestone delivers. */
export function PlannedScreen({ href }: { href: string }) {
  const { label, icon: Icon, frame, milestone, summary } = navItem(href);
  return (
    <section className="flex flex-col gap-6">
      <header className="flex flex-col gap-1">
        <h1 className="text-[26px] font-bold tracking-tight">{label}</h1>
        <p className="text-sm text-muted">{summary}</p>
      </header>
      <div className="flex flex-col items-center gap-3 rounded-card border border-line bg-white px-6 py-16 text-center shadow-card">
        <span className="flex size-14 items-center justify-center rounded-full bg-teal-bg text-teal">
          <Icon size={26} aria-hidden />
        </span>
        <p className="text-base font-semibold">Arrives in {milestone}</p>
        <p className="max-w-md text-sm text-muted">
          {frame ? `Design: Figma frame ${frame}. ` : ""}See IMPLEMENTATION_PLAN.md for the scope of this screen.
        </p>
      </div>
    </section>
  );
}
