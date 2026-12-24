import Link from "next/link";

import { Logo } from "./logo";

/** W01 header on the teal hero. Section links arrive with the full landing page (M7). */
export function SiteHeader() {
  return (
    <header className="bg-teal">
      <div className="mx-auto flex h-20 max-w-6xl items-center justify-between px-6">
        <Link href="/" aria-label="Condo Ride home">
          <Logo />
        </Link>
        <a
          href="#get-the-app"
          className="rounded-control bg-amber px-5 py-2.5 text-sm font-semibold text-ink transition-colors hover:bg-amber-light"
        >
          Get the app
        </a>
      </div>
    </header>
  );
}
