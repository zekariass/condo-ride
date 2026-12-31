import Link from "next/link";
import type { ReactNode } from "react";

import { CONTENT, languagePath } from "@/lib/content";
import type { Language } from "@/lib/shared-trip";
import { SITE } from "@/lib/site";

import { GetTheApp } from "./get-the-app";
import { Logo } from "./logo";

/** The way to the app on every page, then the W01 footer. */
export function SiteFooter({ language }: { language: Language }) {
  const m = CONTENT[language];
  const start = languagePath(language, "");
  const drive = languagePath(language, "/drive");
  return (
    <>
      <section id="get-the-app" className="bg-amber">
        <div className="mx-auto flex max-w-6xl flex-col items-center gap-4 px-6 py-16 text-center">
          <h2 className="text-3xl font-bold tracking-tight sm:text-4xl">{m.closing.title}</h2>
          <GetTheApp language={language} tone="amber" />
        </div>
      </section>
      <footer className="bg-night text-sm text-night-text">
        <div className="mx-auto flex max-w-6xl flex-col gap-10 px-6 py-12 md:flex-row md:justify-between">
          <div className="flex flex-col gap-3">
            <Logo on="night" />
            <p className="max-w-xs">{m.footer.about}</p>
          </div>
          <div className="grid grid-cols-2 gap-x-12 gap-y-8 sm:flex sm:gap-16">
            <Column title={m.footer.product}>
              <FooterLink href={`${start}#how`}>{m.nav.how}</FooterLink>
              <FooterLink href={languagePath(language, "/routes")}>{m.nav.routes}</FooterLink>
              <FooterLink href={`${start}#safety`}>{m.nav.safety}</FooterLink>
              <FooterLink href={`${start}#questions`}>{m.nav.questions}</FooterLink>
            </Column>
            <Column title={m.footer.drivers}>
              <FooterLink href={drive}>{m.nav.drive}</FooterLink>
              <FooterLink href={`${drive}#papers`}>{m.footer.papers}</FooterLink>
            </Column>
            <Column title={m.footer.legal}>
              <FooterLink href={languagePath(language, "/terms")}>{m.footer.terms}</FooterLink>
              <FooterLink href={languagePath(language, "/privacy")}>{m.footer.privacy}</FooterLink>
              <FooterLink href={languagePath(language, "/delete-account")}>{m.footer.deleteAccount}</FooterLink>
            </Column>
            {SITE.contactEmail || SITE.contactPhone ? (
              <Column title={m.footer.contact}>
                {SITE.contactPhone ? <a href={`tel:${SITE.contactPhone.replace(/\s/g, "")}`} className="py-1 hover:underline">{SITE.contactPhone}</a> : null}
                {SITE.contactEmail ? <a href={`mailto:${SITE.contactEmail}`} className="py-1 hover:underline">{SITE.contactEmail}</a> : null}
              </Column>
            ) : null}
          </div>
        </div>
      </footer>
    </>
  );
}

function Column({ title, children }: { title: string; children: ReactNode }) {
  return (
    <div className="flex flex-col gap-1">
      <p className="mb-1 font-semibold text-white">{title}</p>
      {children}
    </div>
  );
}

function FooterLink({ href, children }: { href: string; children: ReactNode }) {
  return (
    <Link href={href} className="py-1 hover:underline">
      {children}
    </Link>
  );
}
