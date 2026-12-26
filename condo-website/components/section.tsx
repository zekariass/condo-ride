import type { ReactNode } from "react";

/** A band across the page with a small label and a heading, as in W01. */
export function Section({ id, label, title, tone = "white", labelTone = "teal", action, centered, children }: {
  id?: string;
  label: string;
  title: string;
  tone?: "white" | "teal" | "canvas";
  labelTone?: "teal" | "amber";
  action?: ReactNode;
  centered?: boolean;
  children: ReactNode;
}) {
  return (
    <section id={id} className={{ white: "bg-white", teal: "bg-teal-bg", canvas: "bg-canvas" }[tone]}>
      <div className="mx-auto flex max-w-6xl flex-col gap-10 px-6 py-16 sm:py-20">
        <div className={`flex flex-wrap items-end justify-between gap-4 ${centered ? "justify-center text-center" : ""}`}>
          <div className="flex flex-col gap-2">
            <Label tone={labelTone}>{label}</Label>
            <h2 className="text-3xl font-bold tracking-tight sm:text-4xl">{title}</h2>
          </div>
          {action}
        </div>
        {children}
      </div>
    </section>
  );
}

export function Label({ tone = "teal", children }: { tone?: "teal" | "amber" | "white"; children: ReactNode }) {
  return <p className={`text-sm font-semibold tracking-wide uppercase ${{ teal: "text-teal", amber: "text-amber-dark", white: "text-white/80" }[tone]}`}>{children}</p>;
}

/** The teal top of every page but the first. */
export function PageTop({ label, title, intro }: { label?: string; title: string; intro: string }) {
  return (
    <div className="bg-teal text-white">
      <div className="mx-auto flex max-w-6xl flex-col gap-3 px-6 pt-8 pb-14">
        {label ? <Label tone="white">{label}</Label> : null}
        <h1 className="max-w-3xl text-4xl font-bold tracking-tight sm:text-5xl">{title}</h1>
        <p className="max-w-2xl text-lg text-white/85">{intro}</p>
      </div>
    </div>
  );
}
