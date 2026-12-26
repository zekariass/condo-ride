import { Download } from "lucide-react";

import { CONTENT } from "@/lib/content";
import type { Language } from "@/lib/shared-trip";
import { inStores, SITE } from "@/lib/site";

/** Store buttons once the app is in a store; until then only that it is coming. */
export function GetTheApp({ language, tone }: { language: Language; tone: "teal" | "amber" }) {
  const m = CONTENT[language].app;
  const muted = tone === "teal" ? "text-white/80" : "text-ink/80";
  if (!inStores) {
    return (
      <div className="flex flex-col gap-1">
        <p className={`text-lg font-semibold ${tone === "teal" ? "text-white" : "text-ink"}`}>{m.soon}</p>
        <p className={muted}>{m.soonBody}</p>
      </div>
    );
  }
  return (
    <div className="flex flex-col gap-3">
      {tone === "amber" ? <p className={muted}>{CONTENT[language].closing.body}</p> : null}
      <div className={`flex flex-wrap gap-3 ${tone === "amber" ? "justify-center" : ""}`}>
        {SITE.appStoreUrl ? <Store href={SITE.appStoreUrl} small={m.appStoreSmall} name={m.appStore} /> : null}
        {SITE.playStoreUrl ? <Store href={SITE.playStoreUrl} small={m.playStoreSmall} name={m.playStore} /> : null}
      </div>
    </div>
  );
}

function Store({ href, small, name }: { href: string; small: string; name: string }) {
  return (
    <a href={href} className="flex items-center gap-3 rounded-control bg-black px-5 py-2.5 text-left text-white">
      <Download aria-hidden className="size-5" />
      <span className="flex flex-col leading-tight">
        <span className="text-xs">{small}</span>
        <span className="font-semibold">{name}</span>
      </span>
    </a>
  );
}
