"use client";

import { Menu } from "lucide-react";
import Link from "next/link";
import { useRef } from "react";

/** The section links on a phone. Opens without JavaScript; a chosen link closes it again. */
export function PhoneMenu({ label, links }: { label: string; links: { href: string; label: string }[] }) {
  const menu = useRef<HTMLDetailsElement>(null);
  return (
    <details ref={menu} className="group relative lg:hidden">
      <summary aria-label={label} className="flex size-11 cursor-pointer list-none items-center justify-center rounded-control text-white group-open:bg-teal-dark [&::-webkit-details-marker]:hidden">
        <Menu aria-hidden className="size-6" />
      </summary>
      <nav aria-label={label} className="absolute top-13 right-0 z-10 flex w-64 flex-col rounded-card bg-white p-2 shadow-card">
        {links.map((link) => (
          <Link
            key={link.href}
            href={link.href}
            className="rounded-control px-4 py-3 font-medium hover:bg-teal-bg"
            onClick={() => {
              if (menu.current) menu.current.open = false;
            }}
          >
            {link.label}
          </Link>
        ))}
      </nav>
    </details>
  );
}
