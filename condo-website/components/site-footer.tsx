import { Logo } from "./logo";

/** W01 footer. Legal pages (privacy, terms) and contact details arrive in M7. */
export function SiteFooter() {
  return (
    <footer className="bg-night">
      <div className="mx-auto flex max-w-6xl flex-col gap-4 px-6 py-12 sm:flex-row sm:items-end sm:justify-between">
        <div className="flex flex-col gap-3">
          <Logo />
          <p className="max-w-sm text-sm text-night-text">
            Shared rides on fixed routes for condominium communities in Addis Ababa.
          </p>
        </div>
        <p className="text-xs text-night-muted">© 2026 Condo Ride</p>
      </div>
    </footer>
  );
}
