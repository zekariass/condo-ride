import type { Metadata } from "next";

import { PageTop } from "@/components/section";
import { CONTENT, pageMetadata } from "@/lib/content";
import { pageLanguage } from "@/lib/language";
import { fill } from "@/lib/shared-trip";
import { SITE } from "@/lib/site";

export async function generateMetadata(): Promise<Metadata> {
  const language = await pageLanguage();
  const m = CONTENT[language].deleteAccount;
  return pageMetadata(language, "/delete-account", m.title, m.intro);
}

/** W07 Delete your account (Figma 120:77). The app stores ask for this address; the deletion itself is in the app. */
export default async function DeleteAccountPage() {
  const { deleteAccount: m, legal } = CONTENT[await pageLanguage()];
  const ways = [SITE.contactPhone, SITE.contactEmail].filter((way) => way !== null);
  return (
    <>
      <PageTop label={m.label} title={m.title} intro={m.intro} />
      <div className="mx-auto flex w-full max-w-6xl flex-col gap-14 px-6 py-14">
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
        <div className="grid gap-5 md:grid-cols-2">
          <What title={m.deletedTitle} items={m.deleted} />
          <What title={m.keptTitle} items={m.kept} />
        </div>
        <div className="grid gap-5 md:grid-cols-2">
          <section className="flex flex-col gap-1 rounded-card bg-teal-bg p-6">
            <h2 className="text-lg font-semibold">{m.copyTitle}</h2>
            <p>{m.copyBody}</p>
          </section>
          <section className="flex flex-col gap-1 rounded-card bg-teal-bg p-6">
            <h2 className="text-lg font-semibold">{m.noAppTitle}</h2>
            <p>{m.noAppBody}</p>
            {ways.length ? <p>{fill(legal.contact, { ways: ways.join(legal.and) })}</p> : null}
          </section>
        </div>
      </div>
    </>
  );
}

function What({ title, items }: { title: string; items: string[] }) {
  return (
    <section className="flex flex-col gap-3 rounded-card bg-canvas p-6">
      <h2 className="text-lg font-semibold">{title}</h2>
      <ul className="flex list-disc flex-col gap-2 pl-5">
        {items.map((item) => (
          <li key={item}>{item}</li>
        ))}
      </ul>
    </section>
  );
}
