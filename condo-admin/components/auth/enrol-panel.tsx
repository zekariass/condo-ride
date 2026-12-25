"use client";

import { useEffect, useRef, useState } from "react";

import { Banner, cls, Skeleton } from "@/components/ui";
import { startEnrolment, type EnrolmentSecret } from "@/lib/actions/auth";
import { t } from "@/lib/strings";

import { CodeForm } from "./code-form";
import { CopyButton } from "./copy-button";

/** Groups of four, as authenticator apps show them. */
const grouped = (secret: string) => secret.replace(/\s+/g, "").replace(/(.{4})(?=.)/g, "$1 ");

/** A00b body (Figma 43:41): QR code + manual key, then the first code. The secret is fetched once after mount. */
export function EnrolPanel() {
  const [data, setData] = useState<EnrolmentSecret | null>(null);
  const [error, setError] = useState<string | null>(null);
  const started = useRef(false);

  useEffect(() => {
    if (started.current) return;
    started.current = true;
    startEnrolment().then((res) => (res.ok ? setData(res.data) : setError(res.message)));
  }, []);

  if (error) return <Banner tone="danger">{error}</Banner>;

  return (
    <div className="flex flex-col gap-5">
      <h2 className="text-[13px] font-semibold">
        <span className="mr-2">1</span>
        {t.auth.enrol.step1}
      </h2>
      <div className="flex justify-center">
        <div className="rounded-xl border border-line bg-white p-3">
          {data ? (
            // eslint-disable-next-line @next/next/no-img-element -- an inline data: SVG; next/image adds nothing here.
            <img src={data.qrSrc} alt={t.auth.enrol.qrAlt} width={150} height={150} className="size-37.5" />
          ) : (
            <Skeleton className="size-37.5" />
          )}
        </div>
      </div>
      <div className="flex flex-col gap-1.5">
        <p className={cls.label}>{t.auth.enrol.manual}</p>
        <div className="flex min-h-11 items-center gap-2 rounded-control bg-canvas py-1.5 pr-1.5 pl-3">
          {data ? (
            <>
              <code className="min-w-0 flex-1 font-mono text-sm font-medium tracking-wide break-all select-all">{grouped(data.secret)}</code>
              <CopyButton value={data.secret} />
            </>
          ) : (
            <span className="text-xs text-muted" aria-live="polite">
              {t.auth.enrol.loadingSecret}
            </span>
          )}
        </div>
      </div>
      <h2 className="text-[13px] font-semibold">
        <span className="mr-2">2</span>
        {t.auth.enrol.step2}
      </h2>
      <CodeForm mode="enrol" />
    </div>
  );
}
