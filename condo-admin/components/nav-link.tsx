"use client";

import Link from "next/link";
import { usePathname } from "next/navigation";
import type { ReactNode } from "react";

const BASE = "flex h-9 items-center gap-3 rounded-control px-3 text-[13px] transition-colors";
const ACTIVE = "bg-teal font-semibold text-white";
const IDLE = "text-sidebar-text hover:bg-white/5 hover:text-white";

type Props = { href: string; children: ReactNode };

function isActive(pathname: string, href: string) {
  return href === "/" ? pathname === "/" : pathname === href || pathname.startsWith(`${href}/`);
}

/** Sidebar link with the A01 active style. Children are the server-rendered icon and label. */
export function NavLink({ href, children }: Props) {
  const active = isActive(usePathname(), href);
  return (
    <Link href={href} aria-current={active ? "page" : undefined} className={`${BASE} ${active ? ACTIVE : IDLE}`}>
      {children}
    </Link>
  );
}

/** Same link without the active state, for the prerendered shell while the pathname is unknown. */
export function NavLinkFallback({ href, children }: Props) {
  return (
    <Link href={href} className={`${BASE} ${IDLE}`}>
      {children}
    </Link>
  );
}
