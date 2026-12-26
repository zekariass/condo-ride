"use client";

import { Card, Frame, LanguageButton } from "@/components/standalone";
import { useLanguage } from "@/components/use-language";
import { APP_LINK, PAYMENT_RETURN } from "@/lib/payment-return";

export function PaymentReturn() {
  const [language, setLanguage] = useLanguage();
  const m = PAYMENT_RETURN[language];
  return (
    <Frame lang={language} action={<LanguageButton language={language} label={m.other} onChange={setLanguage} />}>
      <Card>
        <h1 className="text-2xl font-bold">{m.title}</h1>
        <p>{m.body}</p>
        <a href={APP_LINK} className="mt-2 flex min-h-13 items-center justify-center rounded-control bg-teal px-4 font-semibold text-white">
          {m.button}
        </a>
        <p className="text-sm text-muted">{m.closed}</p>
      </Card>
      <p className="rounded-card bg-amber-light p-4 text-amber-dark">{m.twice}</p>
    </Frame>
  );
}
