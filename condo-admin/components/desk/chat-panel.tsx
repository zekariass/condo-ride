"use client";

import { useState } from "react";

import { ErrorBanner, wideSecondary } from "@/components/payments/parts";
import { problemText } from "@/components/verification/action-dialog";
import type { ActionError } from "@/lib/api";
import type { ReportedChat } from "@/lib/api-types-m7";
import { formatAddisDateTime } from "@/lib/format";
import { t } from "@/lib/strings";

import { Panel, useChange } from "./parts";

const c = t.safety.chat;

/**
 * What passenger and driver wrote to each other, on a report about safety or a call for help. Hidden until somebody
 * asks: the API records who looked. It is gone again when the page is left.
 */
export function ChatPanel({ read }: { read: () => Promise<{ ok: true; data: ReportedChat[] } | ActionError> }) {
  const [chats, setChats] = useState<ReportedChat[] | null>(null);
  const { run, pending, error } = useChange();
  const show = () =>
    run(async () => {
      const res = await read();
      if (res.ok) setChats(res.data);
      return res;
    });
  return (
    <Panel title={c.title}>
      <p className="text-xs text-muted">{c.recorded}</p>
      {chats?.length === 0 ? <p className="text-[13px] text-muted">{c.empty}</p> : null}
      {chats?.map((chat) => (
        <section key={chat.bookingId} className="flex flex-col gap-3 border-t border-line pt-3">
          <h3 className="text-xs font-semibold text-muted">{`${chat.passengerName || t.safety.noName} · ${chat.code}`}</h3>
          <ol className="flex flex-col gap-3">
            {chat.messages.map(({ id, by, text, at }) => (
              <li key={id} className="flex flex-col gap-0.5">
                <span className="text-xs font-medium text-muted">
                  {c.by[by](by === "DRIVER" ? chat.driverName : chat.passengerName)} · <time dateTime={at}>{formatAddisDateTime(at)}</time>
                </span>
                <span className="text-sm break-words whitespace-pre-wrap">{text}</span>
              </li>
            ))}
          </ol>
        </section>
      ))}
      {error ? <ErrorBanner>{problemText(error)}</ErrorBanner> : null}
      {chats ? null : (
        <button type="button" disabled={pending} onClick={show} className={`${wideSecondary} self-start text-teal`}>
          {pending ? t.common.loading : c.show}
        </button>
      )}
    </Panel>
  );
}
