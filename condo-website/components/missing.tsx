import { Logo } from "@/components/logo";
import { CONTENT, languagePath } from "@/lib/content";
import { LANGUAGES } from "@/lib/site";

/** A wrong address says nothing certain about the reader's language, so both are here. */
export function Missing() {
  return (
    <main className="flex flex-1 flex-col items-center gap-8 bg-canvas px-6 py-16">
      <Logo tone="dark" />
      {LANGUAGES.map((language) => {
        const m = CONTENT[language].missing;
        return (
          <section key={language} lang={language} className="flex w-full max-w-md flex-col items-start gap-3 rounded-card bg-white p-6">
            <h1 className="text-xl font-bold">{m.title}</h1>
            <p className="text-muted">{m.body}</p>
            {/* A plain link: the pages of a language have a layout of their own. */}
            <a href={languagePath(language, "")} className="rounded-control bg-teal px-5 py-2.5 font-semibold text-white">
              {m.home}
            </a>
          </section>
        );
      })}
    </main>
  );
}
