import type { Metadata } from "next";

import { PageTop } from "@/components/section";
import { CONTENT, pageMetadata } from "@/lib/content";
import { pageLanguage } from "@/lib/language";

export async function generateMetadata(): Promise<Metadata> {
  const language = await pageLanguage();
  const m = CONTENT[language].drive;
  return pageMetadata(language, "/drive", m.label, m.intro);
}

/** W04 Drive with us (Figma 111:207). The application itself is in the app. */
export default async function DrivePage() {
  const m = CONTENT[await pageLanguage()].drive;
  return (
    <>
      <PageTop label={m.label} title={m.title} intro={m.intro} />
      <div className="mx-auto flex w-full max-w-6xl flex-col gap-14 px-6 py-14">
        <section className="flex flex-col gap-5">
          <h2 className="text-2xl font-bold">{m.whoTitle}</h2>
          <ul className="grid gap-5 md:grid-cols-2">
            {m.who.map((one) => (
              <li key={one.title} className="flex flex-col gap-1 rounded-card bg-teal-bg p-6">
                <h3 className="text-lg font-semibold">{one.title}</h3>
                <p>{one.body}</p>
              </li>
            ))}
          </ul>
          <p className="text-muted">{m.notNow}</p>
        </section>
        <section id="papers" className="flex flex-col gap-5">
          <h2 className="text-2xl font-bold">{m.needTitle}</h2>
          <div className="grid gap-5 md:grid-cols-2">
            <Papers title={m.fromYou} papers={m.papers} />
            <Papers title={m.forVehicle} papers={m.vehiclePapers} />
          </div>
        </section>
        <section className="flex flex-col gap-5">
          <h2 className="text-2xl font-bold">{m.stepsTitle}</h2>
          <ol className="grid gap-5 sm:grid-cols-2 lg:grid-cols-4">
            {m.steps.map((step, index) => (
              <li key={step.title} className="flex flex-col gap-2 rounded-card border border-line p-6">
                <span aria-hidden className="text-2xl font-bold text-amber-dark">{index + 1}</span>
                <h3 className="font-semibold">{step.title}</h3>
                <p className="text-muted">{step.body}</p>
              </li>
            ))}
          </ol>
        </section>
      </div>
    </>
  );
}

function Papers({ title, papers }: { title: string; papers: string[] }) {
  return (
    <div className="flex flex-col gap-3 rounded-card bg-canvas p-6">
      <h3 className="text-lg font-semibold">{title}</h3>
      <ul className="flex list-disc flex-col gap-2 pl-5">
        {papers.map((paper) => (
          <li key={paper}>{paper}</li>
        ))}
      </ul>
    </div>
  );
}
