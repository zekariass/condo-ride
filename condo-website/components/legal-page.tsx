import { CONTENT } from "@/lib/content";
import { am } from "@/lib/legal/am";
import { en } from "@/lib/legal/en";
import { APPLIES_FROM, isDraft, VERSIONS, type LegalName } from "@/lib/legal/versions";
import { fill, longDay, type Language } from "@/lib/shared-trip";
import { SITE } from "@/lib/site";

import { PageTop } from "./section";

const LEGAL = { en, am };

/** W05 Terms of use and privacy policy (Figma 111:312). The app opens these pages from the sign-in. */
export function LegalPage({ name, language }: { name: LegalName; language: Language }) {
  const m = CONTENT[language];
  const sections = LEGAL[language][name];
  const from = APPLIES_FROM[name];
  const ways = [SITE.contactPhone, SITE.contactEmail].filter((way) => way !== null);
  return (
    <>
      <PageTop title={m.footer[name]} intro={fill(m.legal.version, { version: VERSIONS[name] })} />
      <div className="mx-auto grid w-full max-w-6xl gap-10 px-6 py-14 lg:grid-cols-[260px_1fr]">
        <nav aria-label={m.legal.contents} className="text-sm lg:sticky lg:top-8 lg:self-start">
          <p className="mb-2 font-semibold">{m.legal.contents}</p>
          <ol className="flex flex-col">
            {sections.map((section, index) => (
              <li key={section.title}>
                <a href={`#s${index + 1}`} className="block py-1.5 text-teal hover:underline">
                  {`${index + 1}. ${section.title}`}
                </a>
              </li>
            ))}
          </ol>
        </nav>
        <article className="flex max-w-3xl flex-col gap-9 leading-relaxed">
          {isDraft(name) ? (
            <div className="rounded-card bg-amber-light p-5">
              <p className="font-semibold text-amber-dark">{m.legal.draftTitle}</p>
              <p>{m.legal.draftBody}</p>
            </div>
          ) : null}
          {from ? (
            <div className="rounded-card bg-canvas p-5">
              <p className="font-semibold">{fill(m.legal.fromTitle, { date: longDay(from, language) })}</p>
              <p>{m.legal.fromBody}</p>
            </div>
          ) : null}
          {sections.map((section, index) => (
            <section key={section.title} id={`s${index + 1}`} className="flex scroll-mt-6 flex-col gap-3">
              <h2 className="text-xl font-bold">{`${index + 1}. ${section.title}`}</h2>
              {section.body.map((block, at) =>
                typeof block === "string" ? (
                  <p key={at}>{block}</p>
                ) : (
                  <ul key={at} className="flex list-disc flex-col gap-1.5 pl-6">
                    {block.map((item) => (
                      <li key={item}>{item}</li>
                    ))}
                  </ul>
                ),
              )}
            </section>
          ))}
          <p className="border-t border-line pt-6 text-muted">{ways.length ? fill(m.legal.contact, { ways: ways.join(m.legal.and) }) : m.legal.contactNone}</p>
        </article>
      </div>
    </>
  );
}
