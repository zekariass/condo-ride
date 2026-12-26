import type { Metadata } from "next";
import { Check, KeyRound, Navigation, Route, Share2, ShieldCheck, Ticket } from "lucide-react";
import Image from "next/image";
import Link from "next/link";
import { Suspense } from "react";

import rideAm from "@/assets/app-ride-am.webp";
import rideEn from "@/assets/app-ride-en.webp";
import { GetTheApp } from "@/components/get-the-app";
import { RouteHighlights, RouteHighlightsWaiting } from "@/components/routes";
import { Label, Section } from "@/components/section";
import { CONTENT, languagePath, pageMetadata } from "@/lib/content";
import { pageLanguage } from "@/lib/language";
import { inStores } from "@/lib/site";

export async function generateMetadata(): Promise<Metadata> {
  return pageMetadata(await pageLanguage(), "");
}

/** The ride screen of the app with sample data (`…/--/riding/ride/tomorrow?rides=busy&lang=en`), below its top bar. */
const PICTURES = { en: rideEn, am: rideAm };
const STEP_ICONS = [Route, Ticket, Navigation];
const SAFETY_ICONS = [ShieldCheck, KeyRound, Share2];

/** W01 Start page (Figma 29:2). */
export default async function Home() {
  const language = await pageLanguage();
  const m = CONTENT[language];
  return (
    <>
      <div className="bg-teal text-white">
        <div className="mx-auto grid max-w-6xl items-center gap-12 px-6 pt-10 pb-16 lg:grid-cols-[1fr_auto] lg:gap-16 lg:pt-6 lg:pb-14">
          <div className="flex flex-col items-start gap-7">
            {inStores ? null : (
              <p className="flex items-center gap-2 rounded-full bg-white/15 px-4 py-1.5 text-sm font-medium">
                <span aria-hidden className="size-2 rounded-full bg-amber" />
                {m.hero.soon}
              </p>
            )}
            <h1 className="max-w-3xl text-4xl leading-tight font-bold tracking-tight sm:text-6xl">{m.hero.title}</h1>
            <p className="max-w-2xl text-lg text-white/85">{m.hero.body}</p>
            <GetTheApp language={language} tone="teal" />
          </div>
          <Image
            src={PICTURES[language]}
            alt={m.hero.picture}
            preload
            sizes="300px"
            className="mx-auto w-[300px] rounded-[36px] border-8 border-ink bg-canvas pt-4 shadow-card"
          />
        </div>
      </div>
      <ul className="mx-auto grid w-full max-w-6xl grid-cols-2 gap-x-6 gap-y-8 px-6 py-10 lg:grid-cols-4">
        {m.facts.map((fact) => (
          <li key={fact.title}>
            <p className="text-xl font-bold text-teal sm:text-2xl">{fact.title}</p>
            <p className="text-muted">{fact.body}</p>
          </li>
        ))}
      </ul>
      <div className="border-t border-line" />
      <Section id="how" label={m.how.label} title={m.how.title}>
        <ol className="grid gap-5 md:grid-cols-3">
          {m.how.steps.map((step, index) => {
            const Icon = STEP_ICONS[index];
            return (
              <li key={step.title} className="flex flex-col gap-3 rounded-card bg-canvas p-7">
                <div className="flex items-start justify-between">
                  <span className="flex size-12 items-center justify-center rounded-control bg-teal text-white">
                    <Icon aria-hidden className="size-6" />
                  </span>
                  <span aria-hidden className="text-4xl font-bold text-teal-light">{index + 1}</span>
                </div>
                <h3 className="mt-2 text-lg font-semibold">{step.title}</h3>
                <p className="text-muted">{step.body}</p>
              </li>
            );
          })}
        </ol>
      </Section>
      <Suspense fallback={<RouteHighlightsWaiting language={language} />}>
        <RouteHighlights language={language} />
      </Suspense>
      <DriveTeaser m={m} href={languagePath(language, "/drive")} />
      <Section id="safety" label={m.safety.label} title={m.safety.title} tone="canvas" centered>
        <ul className="grid gap-5 md:grid-cols-3">
          {m.safety.points.map((point, index) => {
            const Icon = SAFETY_ICONS[index];
            return (
              <li key={point.title} className="flex flex-col items-center gap-3 rounded-card bg-white p-7 text-center">
                <span className="flex size-14 items-center justify-center rounded-full bg-teal-bg text-teal">
                  <Icon aria-hidden className="size-6" />
                </span>
                <h3 className="text-lg font-semibold">{point.title}</h3>
                <p className="text-muted">{point.body}</p>
              </li>
            );
          })}
        </ul>
      </Section>
      <Section id="questions" label={m.questions.label} title={m.questions.title}>
        <div className="border-t border-line">
          {m.questions.list.map(({ question, answer }, index) => (
            <details key={question} open={index === 0} className="group border-b border-line">
              <summary className="flex cursor-pointer list-none items-center gap-3 py-5 text-lg font-semibold [&::-webkit-details-marker]:hidden">
                <span aria-hidden className="w-4 text-teal group-open:hidden">+</span>
                <span aria-hidden className="hidden w-4 text-teal group-open:inline">−</span>
                {question}
              </summary>
              <p className="max-w-3xl pb-5 pl-7 text-muted">{answer}</p>
            </details>
          ))}
        </div>
      </Section>
    </>
  );
}

function DriveTeaser({ m, href }: { m: (typeof CONTENT)["en"]; href: string }) {
  return (
    <section>
      <div className="mx-auto grid max-w-6xl items-center gap-12 px-6 py-16 sm:py-20 lg:grid-cols-2">
        <div className="flex flex-col items-start gap-5">
          <Label tone="amber">{m.drive.label}</Label>
          <h2 className="text-3xl font-bold tracking-tight sm:text-4xl">{m.drive.teaser}</h2>
          <p className="text-lg text-muted">{m.drive.teaserBody}</p>
          <ul className="flex flex-col gap-3">
            {m.drive.points.map((point) => (
              <li key={point} className="flex items-start gap-3 font-medium">
                <span className="flex size-6 shrink-0 items-center justify-center rounded-full bg-amber-light text-amber-dark">
                  <Check aria-hidden className="size-4" />
                </span>
                {point}
              </li>
            ))}
          </ul>
          <Link href={href} className="mt-2 rounded-control bg-teal px-6 py-3 font-semibold text-white transition-colors hover:bg-teal-dark">
            {m.drive.more}
          </Link>
        </div>
        <div className="flex flex-col gap-6 rounded-card bg-ink p-8 text-white">
          <h3 className="text-xl font-semibold">{m.drive.moneyTitle}</h3>
          <ol className="flex flex-col gap-5">
            {m.drive.money.map((step, index) => (
              <li key={step.title} className="flex gap-4">
                <span aria-hidden className="flex size-8 shrink-0 items-center justify-center rounded-full bg-amber font-bold text-ink">{index + 1}</span>
                <div>
                  <p className="font-semibold">{step.title}</p>
                  <p className="text-white/70">{step.body}</p>
                </div>
              </li>
            ))}
          </ol>
        </div>
      </div>
    </section>
  );
}
